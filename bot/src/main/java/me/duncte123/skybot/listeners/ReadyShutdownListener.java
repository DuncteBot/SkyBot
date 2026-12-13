/*
 * Skybot, a multipurpose discord bot
 *      Copyright (C) 2017  Duncan "duncte123" Sterken & Ramid "ramidzkh" Khan & Maurice R S "Sanduhr32"
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package me.duncte123.skybot.listeners;

import io.sentry.Sentry;
import me.duncte123.botcommons.BotCommons;
import me.duncte123.skybot.EventManager;
import me.duncte123.skybot.SkyBot;
import me.duncte123.skybot.Variables;
import me.duncte123.skybot.database.DataTimers;
import me.duncte123.skybot.web.WebSocketClient;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.events.GenericEvent;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageBulkDeleteEvent;
import net.dv8tion.jda.api.events.message.MessageDeleteEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.events.message.MessageUpdateEvent;
import net.dv8tion.jda.api.events.session.ReadyEvent;
import net.dv8tion.jda.api.events.session.ShutdownEvent;
import net.dv8tion.jda.api.sharding.ShardManager;

import javax.annotation.Nonnull;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static me.duncte123.skybot.utils.ThreadUtils.runOnVirtual;

public class ReadyShutdownListener extends MessageListener {
    private static final int MAX_CRASH_RESTARTS = 3;
    private static final long CRASH_WINDOW_MS = TimeUnit.MINUTES.toMillis(5);

    // Using an atomic boolean because multiple shards are writing to it
    private final AtomicBoolean arePoolsRunning = new AtomicBoolean(false);
    private final AtomicBoolean shutdownStarted = new AtomicBoolean(false);
    private final Map<Integer, Deque<Long>> crashRestartTimestamps = new ConcurrentHashMap<>();
    private final Thread shutdownHook;

    public ReadyShutdownListener(Variables variables) {
        super(variables);

        this.shutdownHook = new Thread(this::shutdownFromHook);
        this.shutdownHook.setName("DuncteBot shutdown hook");

        Runtime.getRuntime().addShutdownHook(this.shutdownHook);
    }

    private void shutdownFromHook() {
        LOGGER.info("Shutting down via shutdown hook");

        final SkyBot bot = SkyBot.getInstance();
        final ShardManager shardManager = bot == null ? null : bot.getShardManager();

        if (shardManager == null) {
            LOGGER.warn("No shard manager available during shutdown hook, only running resource cleanup");
            this.onShutdown(true);
            return;
        }

        EventManager.markRestartingAll(shardManager.getShardsTotal());
        shardManager.shutdown();
        this.onShutdown(true);
    }

    @Override
    public void onEvent(@Nonnull GenericEvent event) {
        switch (event) {
            case MessageUpdateEvent messageUpdate -> this.onGuildMessageUpdate(messageUpdate);
            case MessageReceivedEvent messageReceived -> this.onGuildMessageReceived(messageReceived);
            case SlashCommandInteractionEvent slashEvent -> this.onSlashCommandInteraction(slashEvent);
            case MessageDeleteEvent delete -> this.onGuildMessageDelete(delete);
            case MessageBulkDeleteEvent bulkDelete -> this.onMessageBulkDelete(bulkDelete);
            case ReadyEvent ready -> this.onReady(ready);
            case ShutdownEvent shutdownEvent -> this.onShutdownEvent(shutdownEvent);
            default -> {
            }
        }
    }

    private void onReady(ReadyEvent event) {
        final JDA jda = event.getJDA();
        LOGGER.info("Logged in as {} (Shard {})", jda.getSelfUser().getAsTag(), jda.getShardInfo().getShardId());

        //Start the timers if they have not been started yet
        if (!arePoolsRunning.get() && !this.shutdownStarted.get()) {
            LOGGER.info("Starting spam-cache-cleaner!");
            SkyBot.SYSTEM_POOL.scheduleAtFixedRate(() -> runOnVirtual(spamFilter::clearMessages), 20, 13, TimeUnit.SECONDS);

            // Reset our activity every day
            SkyBot.SYSTEM_POOL.scheduleAtFixedRate(
                () -> jda.getShardManager().setActivityProvider(SkyBot.ACTIVITY_PROVIDER),
                1, 1, TimeUnit.DAYS
            );

            if (
                "psql".equals(this.variables.getConfig().useDatabase) ||
                    "mysql".equals(this.variables.getConfig().useDatabase)
            ) {
                DataTimers.startReminderTimer(this.variables, LOGGER);
                DataTimers.startWarningTimer(this.variables, LOGGER);
                DataTimers.startUnbanTimer(this.variables, LOGGER);
            }

            arePoolsRunning.set(true);

            // Nice first attempt :)
            jda
                //.getGuildById(191245668617158656L)
                .updateCommands()
                .addCommands(this.commandManager.getAllSlashCommands())
                .queue();
        }
    }

    private void onShutdownEvent(ShutdownEvent event) {
        final JDA jda = event.getJDA();
        final JDA.ShardInfo shardInfo = jda.getShardInfo();
        final int shardId = shardInfo == null ? -1 : shardInfo.getShardId();
        final ShardManager shardManager = jda.getShardManager();

        if (EventManager.consumeExpectedShutdown(shardId)) {
            LOGGER.info("Shard {} shut down as expected", shardId);
            return;
        }

        if (this.isFullShutdown(shardManager)) {
            LOGGER.info("All shards are down, shutting down bot");
            this.onShutdown(false);
            return;
        }

        LOGGER.warn("Shard {} shut down unexpectedly, attempting restart", shardId);
        Sentry.captureMessage("Shard " + shardId + " shut down unexpectedly, attempting restart");

        if (this.mayCrashRestart(shardId)) {
            shardManager.restart(shardId);
        } else {
            LOGGER.error("Shard {} has restarted {} times in the last {} minutes, not restarting it again",
                shardId, MAX_CRASH_RESTARTS, TimeUnit.MILLISECONDS.toMinutes(CRASH_WINDOW_MS));
        }
    }

    private boolean isFullShutdown(ShardManager shardManager) {
        return shardManager == null || shardManager.getShardCache().stream()
            .allMatch((shard) -> shard.getStatus() == JDA.Status.SHUTDOWN);
    }

    private boolean mayCrashRestart(int shardId) {
        final long now = System.currentTimeMillis();
        final Deque<Long> timestamps = this.crashRestartTimestamps.computeIfAbsent(
            shardId,
            (id) -> new ConcurrentLinkedDeque<>()
        );

        while (!timestamps.isEmpty() && now - timestamps.peekFirst() > CRASH_WINDOW_MS) {
            timestamps.pollFirst();
        }

        if (timestamps.size() >= MAX_CRASH_RESTARTS) {
            return false;
        }

        timestamps.addLast(now);
        return true;
    }

    private void onShutdown(boolean viaHook) {
        if (!this.shutdownStarted.compareAndSet(false, true)) {
            return;
        }

        try {
            Runtime.getRuntime().removeShutdownHook(this.shutdownHook);
        } catch (final Exception ignored) {}

        final SkyBot bot = SkyBot.getInstance();
        final ShardManager shardManager = bot == null ? null : bot.getShardManager();

        if (shardManager != null) {
            BotCommons.shutdown(shardManager);
        } else {
            BotCommons.shutdown();
        }

        this.redis.shutdown();
        LOGGER.info("Redis shutdown");

        // Kill all threads
        SkyBot.SYSTEM_POOL.shutdown();
        LOGGER.info("System pool shutdown");

        // kill the websocket
        final WebSocketClient client = bot == null ? null : bot.getWebsocketClient();

        if (client != null) {
            client.shutdown();
            LOGGER.info("Websocket client shutdown");
        }

        // shut down weeb.java
        this.variables.getWeebApi().shutdown();
        LOGGER.info("Weeb.java shutdown");

        try {
            this.variables.getDatabase().close();
        } catch (Exception e) {
            LOGGER.error("Failed to close database", e);
        }

        LOGGER.info("Bot and JDA shutdown cleanly");

        if (!viaHook) {
            final Thread exitThread = new Thread(() -> {
                try {
                    Thread.sleep(TimeUnit.SECONDS.toMillis(10));
                } catch (InterruptedException ignored) {}

                LOGGER.warn("JVM is still alive after shutdown, forcing exit");
                System.exit(0);
            });
            exitThread.setName("DuncteBot exit safety net");
            exitThread.setDaemon(true);
            exitThread.start();
        }
    }
}
