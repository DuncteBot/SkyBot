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

import com.dunctebot.models.settings.GuildSetting;
import gnu.trove.map.TLongLongMap;
import gnu.trove.map.TLongObjectMap;
import me.duncte123.botcommons.text.TextColor;
import me.duncte123.skybot.Settings;
import me.duncte123.skybot.Variables;
import me.duncte123.skybot.entities.jda.DunctebotGuild;
import me.duncte123.skybot.utils.GuildSettingsUtils;
import me.duncte123.skybot.utils.ModerationUtils;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.audit.ActionType;
import net.dv8tion.jda.api.audit.AuditLogEntry;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.middleman.AudioChannel;
import net.dv8tion.jda.api.events.GenericEvent;
import net.dv8tion.jda.api.events.guild.*;
import net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent;

import javax.annotation.Nonnull;
import java.util.Optional;

public class GuildListener extends BaseListener {

    public GuildListener(Variables variables) {
        super(variables);
    }

    @Override
    public void onEvent(@Nonnull GenericEvent event) {
        switch (event) {
            case GuildJoinEvent guildJoin -> this.onGuildJoin(guildJoin);
            case GuildLeaveEvent guildLeave -> this.onGuildLeave(guildLeave);
            case GuildVoiceUpdateEvent guildVoiceMove -> this.onGuildVoiceMove(guildVoiceMove);
            case GuildBanEvent guildBan -> this.onGuildBan(guildBan);
            case GuildUnbanEvent guildUnban -> this.onGuildUnban(guildUnban);
            case GuildReadyEvent guildReady -> this.onGuildReady(guildReady);
            default -> {
            }
        }
    }

    private void onGuildReady(GuildReadyEvent event) {
        if (event.getGuild().getIdLong() == Settings.SUPPORT_GUILD_ID) {
            // Load the members into the member cache
            event.getGuild().loadMembers()
                .onSuccess((unused) -> LOGGER.info("Loaded members for DuncteBot guild"))
                .onError((e) -> LOGGER.error("Failed to load members for DuncteBot guild", e));
        }
    }

    private void onGuildJoin(GuildJoinEvent event) {
        final Guild guild = event.getGuild();

        if (isBotfarm(guild)) {
            return;
        }

        LOGGER.info("{}Joining guild {}, ID: {} on shard {}{}",
            TextColor.GREEN,
            guild.getName(),
            guild.getId(),
            guild.getJDA().getShardInfo().getShardId(),
            TextColor.RESET
        );

        GuildSettingsUtils.registerNewGuild(guild.getIdLong(), variables);
    }

    private void onGuildLeave(GuildLeaveEvent event) {
        final Guild guild = event.getGuild();

        LOGGER.info("{}Leaving guild: {} ({}).{}",
            TextColor.RED,
            guild.getName(),
            guild.getId(),
            TextColor.RESET
        );
    }

    // TODO: keep for reference
    /*private void onGuildVoiceLeave(GuildVoiceLeaveEvent event) {
        final Guild guild = event.getGuild();
        final LavalinkManager manager = LavalinkManager.INS;

        handleVcAutoRole(guild, event.getMember(), event.getChannelLeft(), true);

        if (!manager.isConnected(guild)) {
            return;
        }

        if (event.getMember().equals(guild.getSelfMember())) {
            return;
        }

        final AudioChannelUnion channel = manager.getConnectedChannel(guild);

        if (channel == null) {
            return;
        }

        if (!event.getChannelLeft().equals(channel)) {
            return;
        }

        channelCheckThing(guild, event.getChannelLeft());
    }

    private void onGuildVoiceJoin(GuildVoiceJoinEvent event) {
        final Guild guild = event.getGuild();
        final Member member = event.getMember();
        final Member self = guild.getSelfMember();
        final VoiceChannel channel = event.getChannelJoined();

        if (member.equals(self)) {
            if (channel.getType() == ChannelType.STAGE) {
                requestToSpeak(guild, self, channel);
                return;
            }

            channelCheckThing(guild, channel);
            return;
        }

        handleVcAutoRole(guild, member, channel, false);
    }*/

    private void onGuildVoiceMove(GuildVoiceUpdateEvent event) {
        final Guild guild = event.getGuild();
        final AudioChannel channelLeft = event.getChannelLeft();
        final AudioChannel channelJoined = event.getChannelJoined();
        final Member member = event.getMember();

        // Autorole
        if (channelJoined != null) {
            handleVcAutoRole(guild, member, channelJoined, false);
        } else if (channelLeft != null) {
            handleVcAutoRole(guild, member, channelLeft, true);
        }
    }

    private void onGuildUnban(GuildUnbanEvent event) {
        modLogBanUnban(ActionType.UNBAN, event.getUser(), event.getGuild());
    }

    private void onGuildBan(GuildBanEvent event) {
        modLogBanUnban(ActionType.BAN, event.getUser(), event.getGuild());
    }

    private void modLogBanUnban(ActionType type, User user, Guild guild) {
        if (!guild.getSelfMember().hasPermission(Permission.VIEW_AUDIT_LOGS)) {
            return;
        }

        final DunctebotGuild dbg = new DunctebotGuild(guild, variables);
        final GuildSetting settings = dbg.getSettings();

        if (settings.getLogChannel() < 1) {
            return;
        }

        // If unban and unban logging is disabled
        if (type == ActionType.UNBAN && !settings.isUnbanLogging()) {
            return;
        }

        // If ban and ban logging is disabled
        if (type == ActionType.BAN && !settings.isBanLogging()) {
            return;
        }

        guild.retrieveAuditLogs()
            .cache(false)
            .type(type)
            .limit(10)
            .queue((actions) -> {
                final long selfId = guild.getSelfMember().getIdLong();
                final Optional<AuditLogEntry> optionalAction = actions.stream()
                    // ignore any actions that where done by the bot
                    .filter((action) -> action.getUser() != null && action.getUser().getIdLong() != selfId)
                    // Find the action with our banned user
                    .filter((action) -> action.getTargetIdLong() == user.getIdLong())
                    .findFirst();

                if (optionalAction.isPresent()) {
                    final AuditLogEntry action = optionalAction.get();

                    // we filter on null users
                    //noinspection ConstantConditions
                    ModerationUtils.modLog(
                        action.getUser(),
                        user,
                        type == ActionType.BAN ? "banned" : "unbanned",
                        action.getReason(),
                        null,
                        dbg
                    );
                }
            });
    }

    private void handleVcAutoRole(Guild guild, Member member, AudioChannel channel, boolean remove) {
        final long guildId = guild.getIdLong();
        final TLongObjectMap<TLongLongMap> vcAutoRoleCache = variables.getVcAutoRoleCache();

        if (!vcAutoRoleCache.containsKey(guildId)) {
            return;
        }

        final TLongLongMap vcToRolePair = vcAutoRoleCache.get(guildId);

        if (vcToRolePair.get(channel.getIdLong()) > 0) {
            final Member self = guild.getSelfMember();
            final Role role = guild.getRoleById(vcToRolePair.get(channel.getIdLong()));

            // TODO: seems like self.canInteract(member) is not needed here.

            if (role != null && self.canInteract(role) && self.hasPermission(Permission.MANAGE_ROLES)) {
                if (remove) {
                    guild
                        .removeRoleFromMember(member, role)
                        .reason("VC auto role removed")
                        .queue();
                } else {
                    guild
                        .addRoleToMember(member, role)
                        .reason("VC auto role applied")
                        .queue();
                }
            }
        }
    }
}
