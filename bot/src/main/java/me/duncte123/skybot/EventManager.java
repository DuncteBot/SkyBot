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

package me.duncte123.skybot;

import io.sentry.Sentry;
import me.duncte123.skybot.commands.mod.DeHoistListener;
import me.duncte123.skybot.listeners.GuildListener;
import me.duncte123.skybot.listeners.GuildMemberListener;
import me.duncte123.skybot.listeners.InviteTrackingListener;
import me.duncte123.skybot.listeners.ReadyShutdownListener;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.events.GenericEvent;
import net.dv8tion.jda.api.hooks.EventListener;
import net.dv8tion.jda.api.hooks.IEventManager;
import net.jodah.expiringmap.ExpiringMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static me.duncte123.skybot.utils.AirUtils.setJDAContext;

public class EventManager implements IEventManager {

    private static final Logger LOGGER = LoggerFactory.getLogger(EventManager.class);
    private static final Map<Integer, Long> RESTARTING_SHARDS = ExpiringMap.<Integer, Long>builder()
        .expiration(5, TimeUnit.MINUTES)
        .build();

    private final ReactionHandler reactionHandler = new ReactionHandler();
    private final InviteTrackingListener inviteTracker;
    private final List<EventListener> listeners = new ArrayList<>();

    private final ExecutorService eventExecutor = Executors.newThreadPerTaskExecutor(
        (r) -> Thread.ofVirtual().name("Dunctebot-Event-Thread").unstarted(r)
    );

    public static void markRestarting(int shardId) {
        RESTARTING_SHARDS.put(shardId, System.currentTimeMillis());
    }

    public static void markRestartingAll(int totalShards) {
        for (int shardId = 0; shardId < totalShards; shardId++) {
            markRestarting(shardId);
        }
    }

    public static boolean consumeExpectedShutdown(int shardId) {
        return RESTARTING_SHARDS.remove(shardId) != null;
    }

    /* package */ EventManager(Variables variables) {
        final GuildMemberListener guildMemberListener = new GuildMemberListener(variables);
        final GuildListener guildListener = new GuildListener(variables);
        final ReadyShutdownListener readyShutdownListener = new ReadyShutdownListener(variables); // Extends the message listener
        final DeHoistListener deHoistListener = new DeHoistListener(variables);
        final ShardWatcher shardWatcher = new ShardWatcher();
        this.inviteTracker = new InviteTrackingListener(variables);

        this.listeners.add(guildMemberListener);
        this.listeners.add(guildListener);
        this.listeners.add(readyShutdownListener);
        this.listeners.add(deHoistListener);
        this.listeners.add(reactionHandler);
        this.listeners.add(shardWatcher);
        this.listeners.add(inviteTracker);
    }

    @Override
    public void register(@Nonnull Object listener) {
        throw new IllegalArgumentException();
    }

    @Override
    public void unregister(@Nonnull Object listener) {
        throw new IllegalArgumentException();
    }


    @Override
    public void handle(@Nonnull GenericEvent event) {
        final JDA.ShardInfo shardInfo = event.getJDA().getShardInfo();

        if (shardInfo != null && RESTARTING_SHARDS.containsKey(shardInfo.getShardId())) {
            return;
        }

        for (final EventListener listener : this.listeners) {
            eventExecutor.submit(() -> {
                try {
                    setJDAContext(event.getJDA());
                    listener.onEvent(event);
                }
                catch (Throwable thr) {
                    LOGGER.error(
                        "Error while handling event at %s(%s); %s".formatted(
                            event.getClass().getName(),
                            listener.getClass().getSimpleName(),
                            thr.getMessage()
                        ),
                        thr
                    );

                    Sentry.captureException(thr);
                }
            });
        }
    }

    @Override
    @Nonnull
    public List<Object> getRegisteredListeners() {
        return Collections.unmodifiableList(this.listeners);
    }

    public ReactionHandler getReactionHandler() {
        return this.reactionHandler;
    }

    public InviteTrackingListener getInviteTracker() {
        return this.inviteTracker;
    }
}
