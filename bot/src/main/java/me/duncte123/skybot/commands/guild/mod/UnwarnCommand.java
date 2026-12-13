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

package me.duncte123.skybot.commands.guild.mod;

import me.duncte123.skybot.Variables;
import me.duncte123.skybot.entities.jda.DunctebotGuild;
import me.duncte123.skybot.objects.command.CommandContext;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import org.jetbrains.annotations.NotNull;

import javax.annotation.Nonnull;
import java.util.List;

import static me.duncte123.botcommons.messaging.MessageUtils.sendMsg;
import static me.duncte123.skybot.utils.ModerationUtils.modLog;

public class UnwarnCommand extends ModBaseCommand {
    public UnwarnCommand() {
        this.requiresArgs = true;
        this.name = "unwarn";
        this.help = "Removes the latest warning of a user in this server";
        this.usage = "<@user>";
        this.userPermissions = new Permission[]{
            Permission.KICK_MEMBERS,
        };
    }

    @Override
    protected void configureSlashSupport(@NotNull SlashCommandData baseData) {
        baseData.addOptions(
            new OptionData(
                OptionType.USER,
                "user",
                "The user to remove the latest warning from",
                true
            )
        );
    }

    @Override
    public void handleEvent(@NotNull SlashCommandInteractionEvent event, @NotNull DunctebotGuild guild, @NotNull Variables variables) {
        final User target = event.getOption("user").getAsUser();
        final User mod = event.getUser();

        event.deferReply().queue();

        variables.getDatabase().deleteLatestWarningForUser(
            target.getIdLong(),
            guild.getIdLong()
        ).thenAccept((latestWarning) -> {
            if (latestWarning == null) {
                event.getHook()
                    .editOriginal("This user has no active warnings")
                    .queue();

                return;
            }

            event.getHook()
                .editOriginal(String.format(
                    "Latest warning for _%s_ removed\nReason was: %s",
                    target.getAsTag(),
                    latestWarning.getReason()
                ))
                .queue();

            modLog(String.format(
                "**%s** removed the latest warning for **%s**\nReason was: %s",
                mod.getAsTag(),
                target.getAsTag(),
                latestWarning.getReason()
            ), guild);
        });
    }

    @Override
    public void execute(@Nonnull CommandContext ctx) {
        final List<Member> mentioned = ctx.getMentionedArg(0);

        if (mentioned.isEmpty()) {
            sendMsg(ctx, "No users found for query");

            return;
        }

        final DunctebotGuild guild = ctx.getGuild();
        final User target = mentioned.get(0).getUser();

        ctx.getDatabase().deleteLatestWarningForUser(
            target.getIdLong(),
            guild.getIdLong()
        ).thenAccept((latestWarning) -> {
            if (latestWarning == null) {
                sendMsg(ctx, "This user has no active warnings");

                return;
            }

            sendMsg(ctx, String.format("Latest warning for _%s_ removed\nReason was: %s", target.getAsTag(), latestWarning.getReason()));
            modLog(String.format(
                "**%s** removed the latest warning for **%s**\nReason was: %s",
                ctx.getAuthor().getAsTag(),
                target.getAsTag(),
                latestWarning.getReason()
            ), guild);
        });
    }
}
