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

import me.duncte123.durationparser.DurationParser;
import me.duncte123.durationparser.ParsedDuration;
import me.duncte123.skybot.Variables;
import me.duncte123.skybot.entities.jda.DunctebotGuild;
import me.duncte123.skybot.objects.command.CommandContext;
import me.duncte123.skybot.objects.command.Flag;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import org.jetbrains.annotations.NotNull;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static com.dunctebot.models.utils.DateUtils.getDatabaseDateFormat;
import static me.duncte123.botcommons.messaging.MessageUtils.sendMsg;
import static me.duncte123.botcommons.messaging.MessageUtils.sendSuccess;
import static me.duncte123.skybot.utils.ModerationUtils.canInteract;
import static me.duncte123.skybot.utils.ModerationUtils.modLog;

public class TempBanCommand extends ModBaseCommand {

    public TempBanCommand() {
        this.requiresArgs = true;
        this.requiredArgCount = 2;
        this.name = "tempban";
        this.help = "Temporally bans a user from the server **(THIS WILL DELETE MESSAGES)**";
        this.usage = "<@user> <time><w/d/h/m/s> [-r Reason]";
        this.botPermissions = new Permission[]{
            Permission.BAN_MEMBERS,
        };
        this.flags = new Flag[]{
            new Flag(
                'r',
                "reason",
                "Sets the reason for this ban"
            ),
        };
    }

    @Override
    protected void configureSlashSupport(@NotNull SlashCommandData baseData) {
        baseData.addOptions(
            new OptionData(
                OptionType.USER,
                "user",
                "The user that you want to ban.",
                true
            ),
            new OptionData(
                OptionType.STRING,
                "duration",
                "How long the ban lasts, e.g. 1d2h",
                true
            ),
            new OptionData(
                OptionType.STRING,
                "reason",
                "The reason for this ban",
                false
            )
        );
    }

    @Override
    public void handleEvent(@NotNull SlashCommandInteractionEvent event, @NotNull DunctebotGuild guild, @NotNull Variables variables) {
        final Member toBanMember = event.getOption("user").getAsMember();
        final Member moderator = event.getMember();

        if (moderator.equals(toBanMember)) {
            event.reply("You cannot ban yourself")
                .setEphemeral(true)
                .queue();
            return;
        }

        if (!canInteract(moderator, toBanMember, "ban", event.getChannel())) {
            return;
        }

        final ParsedDuration duration = getDuration(event.getOption("duration").getAsString(), event);

        if (duration == null) {
            return;
        }

        final String reason = Optional.ofNullable(event.getOption("reason"))
            .map(OptionMapping::getAsString)
            .orElse("No reason given");

        final String finalUnbanDate = getDatabaseDateFormat(duration);
        final User modUser = moderator.getUser();
        final User toBan = toBanMember.getUser();

        guild.ban(toBan, 1, TimeUnit.DAYS)
            .reason(String.format("%#s: %s", modUser, reason))
            .queue((ignored) -> {
                if (duration.getSeconds() > 0) {
                    variables.getDatabase().createBan(
                        modUser.getIdLong(),
                        toBan.getIdLong(),
                        finalUnbanDate,
                        guild.getIdLong()
                    );

                    modLog(modUser, toBan, "banned", reason, duration.toString(), guild);
                } else {
                    LOGGER.error("Perm ban code in temp ban ran {}", event.getCommandString());
                    modLog(modUser, toBan, "banned", reason, null, guild);
                }

                event.reply("User has been banned").queue();
            });
    }

    @Override
    public void execute(@Nonnull CommandContext ctx) {
        final List<String> args = ctx.getArgs();
        final List<Member> mentioned = ctx.getMentionedArg(0);

        if (mentioned.isEmpty()) {
            sendMsg(ctx, "I could not find any members with name " + args.get(0));
            return;
        }

        final Member toBanMember = mentioned.get(0);

        if (toBanMember.equals(ctx.getMember())) {
            sendMsg(ctx, "You cannot ban yourself");
            return;
        }

        if (!canInteract(ctx.getMember(), toBanMember, "ban", ctx.getChannel())) {
            return;
        }

        final ParsedDuration duration = getDuration(args.get(1), getName(), ctx, ctx.getPrefix());

        if (duration == null) {
            return;
        }

        String reason = "No reason given";
        final var flags = ctx.getParsedFlags(this);

        if (flags.containsKey("r")) {
            reason = String.join(" ", flags.get("r"));
        } else if (args.size() > 2) {
            final var example = "\nExample: `%stempban %s %s -r %s`".formatted(
                ctx.getPrefix(), args.get(0), args.get(1), String.join(" ", args.subList(2, args.size()))
            );

            sendMsg(ctx, "Hint: if you want to set a reason, use the `-r` flag" + example);
        }

        final String finalUnbanDate = getDatabaseDateFormat(duration);
        final String fReason = reason;
        final User toBan = toBanMember.getUser();

        ctx.getGuild().ban(toBan, 1, TimeUnit.DAYS)
            .reason(String.format("%#s: %s", ctx.getAuthor(), fReason))
            .queue(
            (ignored) -> {
                if (duration.getSeconds() > 0) {
                    ctx.getDatabase().createBan(
                        ctx.getAuthor().getIdLong(),
                            toBan.getIdLong(),
                        finalUnbanDate,
                        ctx.getGuild().getIdLong()
                    );

                    modLog(ctx.getAuthor(), toBan, "banned", fReason, duration.toString(), ctx.getGuild());
                } else {
                    LOGGER.error("Perm ban code in temp ban ran {}", args);
                    modLog(ctx.getAuthor(), toBan, "banned", fReason, null, ctx.getGuild());
                }
            }
        );

        sendSuccess(ctx.getMessage());
    }

    @Nullable
    public static ParsedDuration getDuration(String arg, String name, CommandContext ctx, String prefix) {
        Optional<ParsedDuration> optionalDuration;

        try {
            optionalDuration = DurationParser.parse(arg);
        }
        catch (IllegalArgumentException ignored) {
            optionalDuration = Optional.empty();
        }

        if (optionalDuration.isEmpty()) {
            sendMsg(ctx, "Usage is `" + prefix + name + " <@user> <time><w/d/h/m/s> [Reason]`");

            return null;
        }

        final ParsedDuration duration = optionalDuration.get();

        if (duration.getMilis() == 0) {
            sendMsg(ctx, "Your specified time is too short or the time syntax is invalid.");

            return null;
        }

        if (duration.getSeconds() < 30) {
            sendMsg(ctx, "Minimum duration is 30 seconds");

            return null;
        }

        return duration;
    }

    @Nullable
    public static ParsedDuration getDuration(String arg, SlashCommandInteractionEvent event) {
        Optional<ParsedDuration> optionalDuration;

        try {
            optionalDuration = DurationParser.parse(arg);
        }
        catch (IllegalArgumentException ignored) {
            optionalDuration = Optional.empty();
        }

        if (optionalDuration.isEmpty()) {
            event.reply("Invalid duration syntax, example: `1d2h` (w/d/h/m/s)")
                .setEphemeral(true)
                .queue();

            return null;
        }

        final ParsedDuration duration = optionalDuration.get();

        if (duration.getMilis() == 0) {
            event.reply("Your specified time is too short or the time syntax is invalid.")
                .setEphemeral(true)
                .queue();

            return null;
        }

        if (duration.getSeconds() < 30) {
            event.reply("Minimum duration is 30 seconds")
                .setEphemeral(true)
                .queue();

            return null;
        }

        return duration;
    }
}
