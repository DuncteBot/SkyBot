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
import me.duncte123.skybot.objects.command.Flag;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import org.jetbrains.annotations.NotNull;

import javax.annotation.Nonnull;

import java.util.List;
import java.util.Optional;

import static me.duncte123.botcommons.messaging.MessageUtils.sendMsg;
import static me.duncte123.skybot.utils.ModerationUtils.modLog;

public class UnbanCommand extends ModBaseCommand {

    public UnbanCommand() {
        this.requiresArgs = true;
        this.name = "unban";
        this.aliases = new String[]{
            "ban't",
            "pardon",
        };
        this.help = "Removes the ban for a user";
        this.usage = "<@user> [-r reason]";
        this.botPermissions = new Permission[]{
            Permission.BAN_MEMBERS,
        };
        this.flags = new Flag[]{
            new Flag(
                'r',
                "reason",
                "Sets the reason for this unban"
            ),
        };
    }

    @Override
    protected void configureSlashSupport(@NotNull SlashCommandData baseData) {
        baseData.addOptions(
            new OptionData(
                OptionType.STRING,
                "user",
                "The username, tag or id of the user to unban",
                true
            ),
            new OptionData(
                OptionType.STRING,
                "reason",
                "The reason for this unban",
                false
            )
        );
    }

    @Override
    public void handleEvent(@NotNull SlashCommandInteractionEvent event, @NotNull DunctebotGuild guild, @NotNull Variables variables) {
        final String query = event.getOption("user").getAsString();
        final User mod = event.getUser();
        final String reasonText = Optional.ofNullable(event.getOption("reason"))
            .map(OptionMapping::getAsString)
            .orElse(null);

        guild.retrieveBanList().queue((list) -> {
            for (final Guild.Ban ban : list) {
                final User bannedUser = ban.getUser();
                final String userFormatted = bannedUser.getAsTag();

                if (bannedUser.getName().equalsIgnoreCase(query) || bannedUser.getId().equals(query) ||
                    userFormatted.equalsIgnoreCase(query)) {

                    String reason = "Unbanned by " + mod.getAsTag();

                    if (reasonText != null) {
                        reason = mod.getAsTag() + ": " + reasonText;
                    }

                    guild.unban(bannedUser)
                        .reason(reason)
                        .queue();

                    event.reply("User " + userFormatted + " unbanned.").queue();
                    modLog(mod, bannedUser, "unbanned", reason, null, guild);
                    return;
                }
            }

            event.reply("This user is not banned").queue();
        });
    }

    @Override
    public void execute(@Nonnull CommandContext ctx) {
        final var flags = ctx.getParsedFlags(this);
        final String argsJoined = String.join(" ", flags.get("undefined"));
        final User mod = ctx.getAuthor();
        final List<String> args = ctx.getArgs();

        ctx.getJDAGuild().retrieveBanList().queue((list) -> {
            for (final Guild.Ban ban : list) {
                final User bannedUser = ban.getUser();
                final String userFormatted = bannedUser.getAsTag();

                if (bannedUser.getName().equalsIgnoreCase(argsJoined) || bannedUser.getId().equals(argsJoined) ||
                    userFormatted.equalsIgnoreCase(argsJoined)) {

                    String reason = "Unbanned by " + mod.getAsTag();

                    if (flags.containsKey("r")) {
                        reason = mod.getAsTag() + ": " + String.join(" ", flags.get("r"));
                    } else if (args.size() > 1) {
                        final var example = "\nExample: `%sunban %s -r %s`".formatted(
                            ctx.getPrefix(), args.get(0), String.join(" ", args.subList(1, args.size()))
                        );

                        sendMsg(ctx, "Hint: if you want to set a reason, use the `-r` flag" + example);
                    }

                    ctx.getJDAGuild()
                        .unban(bannedUser)
                        .reason(reason)
                        .queue();

                    sendMsg(ctx, "User " + userFormatted + " unbanned.");
                    modLog(mod, ban.getUser(), "unbanned", reason, null, ctx.getGuild());
                    return;
                }
            }

            sendMsg(ctx, "This user is not banned");
        });
    }
}
