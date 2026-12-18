package talk.phreox.hqbot.module;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import talk.phreox.bot.automation.AutoMod;
import talk.phreox.bot.automation.SpaceCache;
import talk.phreox.bot.client.PhreoxRestClient;
import talk.phreox.bot.command.CommandContext;
import talk.phreox.bot.command.CommandManager;
import talk.phreox.bot.command.CommandOption;
import talk.phreox.bot.command.CommandSpec;
import talk.phreox.bot.command.DurationParser;
import talk.phreox.bot.event.EventBus;
import talk.phreox.bot.event.ModalSubmitEvent;
import talk.phreox.bot.message.ChannelType;
import talk.phreox.bot.message.Embed;
import talk.phreox.bot.message.MessageCreate;
import talk.phreox.bot.message.Modal;
import talk.phreox.bot.message.ModalField;
import talk.phreox.hqbot.store.WarningStore;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Staff moderation toolkit ({@code /warn}, {@code /warnings}, {@code /clearwarns}, {@code /timeout}, {@code /kick},
 * {@code /ban}, {@code /purge}, {@code /temprole}) paired with live {@code #audit-log} embeds and {@link AutoMod}.
 */
public final class ModerationModule {

    private static final Logger LOGGER = LoggerFactory.getLogger(ModerationModule.class);
    private static final int MAX_PURGE = 100;
    public static final String MODAL_VOICE_MOVE = "ignis:modal:voice_move";

    private final PhreoxRestClient rest;
    private final SpaceCache cache;
    private final WarningStore store;
    private final AuditLogger audit;

    public ModerationModule(PhreoxRestClient rest, SpaceCache cache, WarningStore store, AuditLogger audit) {
        this.rest = rest;
        this.cache = cache;
        this.store = store;
        this.audit = audit;
    }

    public AutoMod register(EventBus bus, CommandManager commands) {
        commands.register(CommandSpec.builder("warn")
                .description("Issue a warning to a member (3 warnings trigger a 1h timeout)")
                .category("Moderation")
                .requirePermission("timeoutMembers")
                .option(CommandOption.user("user", "Target member", true))
                .option(CommandOption.string("reason", "Reason for warning", true))
                .handler(this::handleWarn)
                .build());

        commands.register(CommandSpec.builder("warnings")
                .description("View active warnings for a member")
                .category("Moderation")
                .requirePermission("timeoutMembers")
                .option(CommandOption.user("user", "Target member", true))
                .handler(this::handleWarnings)
                .build());

        commands.register(CommandSpec.builder("clearwarns")
                .description("Clear all warnings for a member")
                .category("Moderation")
                .requirePermission("timeoutMembers")
                .option(CommandOption.user("user", "Target member", true))
                .handler(this::handleClearWarnings)
                .build());

        commands.register(CommandSpec.builder("timeout")
                .description("Temporarily mute a member (e.g. 15m, 2h, 7d)")
                .category("Moderation")
                .requirePermission("timeoutMembers")
                .option(CommandOption.user("user", "Target member", true))
                .option(CommandOption.duration("duration", "Timeout duration", true))
                .option(CommandOption.string("reason", "Reason", false))
                .handler(this::handleTimeout)
                .build());

        commands.register(CommandSpec.builder("kick")
                .description("Kick a member from the space")
                .category("Moderation")
                .requirePermission("kickMembers")
                .option(CommandOption.user("user", "Target member", true))
                .option(CommandOption.string("reason", "Reason", false))
                .handler(this::handleKick)
                .build());

        commands.register(CommandSpec.builder("ban")
                .description("Ban a member from the space")
                .category("Moderation")
                .requirePermission("banMembers")
                .option(CommandOption.user("user", "Target member", true))
                .option(CommandOption.string("reason", "Reason", false))
                .handler(this::handleBan)
                .build());

        commands.register(CommandSpec.builder("purge")
                .description("Delete up to 100 recent messages in this channel")
                .category("Moderation")
                .requirePermission("manageMessages")
                .option(CommandOption.integer("count", "Number of messages (1-100)", true))
                .handler(this::handlePurge)
                .build());

        commands.register(CommandSpec.builder("temprole")
                .description("Assign a temporary role with automatic expiration")
                .category("Moderation")
                .requirePermission("manageRoles")
                .option(CommandOption.user("user", "Target member", true))
                .option(CommandOption.role("role", "Role ID or name", true))
                .option(CommandOption.duration("duration", "Duration (e.g. 1h, 7d)", true))
                .handler(this::handleTempRole)
                .build());

        commands.register(CommandSpec.builder("move")
                .description("Move one or more voice members to another voice channel (or open interactive modal)")
                .category("Moderation")
                .requirePermission("moveMembers")
                .option(CommandOption.user("user", "Target voice member", false))
                .option(CommandOption.channel("channel", "Destination voice channel", false))
                .handler(this::handleVoiceMove)
                .build());

        commands.register(CommandSpec.builder("disconnect")
                .description("Disconnect a member from their current voice channel")
                .category("Moderation")
                .requirePermission("moveMembers")
                .option(CommandOption.user("user", "Target voice member", true))
                .handler(this::handleVoiceDisconnect)
                .build());

        bus.on(ModalSubmitEvent.class, this::onModalSubmit);

        var autoMod = createAutoMod();
        autoMod.attach(bus);
        return autoMod;
    }

    public AutoMod createAutoMod() {
        return AutoMod.builder()
                .spamThreshold(5, Duration.ofSeconds(5))
                .blockExternalInvites(true)
                .allowedInviteDomains(List.of("phreox.talk", "phreox.com"))
                .exemptUsers(audit::isStaff)
                .onViolation(this::handleAutoModViolation)
                .build();
    }

    private void handleWarn(CommandContext context) {
        var target = context.argUser("user").orElseThrow();
        var reason = context.argString("reason", "No reason provided");
        var result = store.addWarning(context.spaceId(), target, context.userId(), reason);

        var escalatedNote = "";
        if (result.shouldTimeout()) {
            try {
                rest.timeoutMember(context.spaceId(), target, result.timeoutDuration(), "Auto-escalation: reached " + result.totalWarnings() + " warnings");
                escalatedNote = "\n⚡ **Auto-Escalation:** Member timed out for `" + DurationParser.format(result.timeoutDuration()) + "`.";
            } catch (RuntimeException exception) {
                LOGGER.warn("Failed to apply auto-escalation timeout to {}: {}", target, exception.getMessage());
                escalatedNote = "\n⚠️ Auto-escalation timeout could not be applied automatically.";
            }
        }

        var embed = Embed.builder()
                .title("⚠️ Member Warned")
                .description("<@" + target + "> received warning **#" + result.totalWarnings() + "**." + escalatedNote)
                .color(result.shouldTimeout() ? Embed.COLOR_DANGER : Embed.COLOR_WARNING)
                .field("Reason", reason, false)
                .field("Moderator", "<@" + context.userId() + ">", true)
                .field("Warning ID", "`" + result.warning().id() + "`", true)
                .timestamp(Instant.now())
                .build();

        context.replyEmbed(embed);
        audit.log(context.spaceId(), embed);
    }

    private void handleWarnings(CommandContext context) {
        var target = context.argUser("user").orElseThrow();
        var list = store.warnings(context.spaceId(), target);

        if (list.isEmpty()) {
            context.replyEmbed(Embed.builder()
                    .title("Warnings for " + target)
                    .description("<@" + target + "> has a clean record (0 warnings).")
                    .color(Embed.COLOR_SUCCESS)
                    .build());
            return;
        }

        var lines = new StringBuilder();
        for (int index = 0; index < list.size(); index++) {
            var item = list.get(index);
            if (!lines.isEmpty()) {
                lines.append('\n');
            }
            lines.append("**").append(index + 1).append(".** `").append(item.id()).append("` — ")
                    .append(item.reason()).append(" *(by <@").append(item.moderatorId()).append(">)*");
        }

        context.replyEmbed(Embed.builder()
                .title("Warnings (" + list.size() + ")")
                .description(lines.toString())
                .color(Embed.COLOR_WARNING)
                .footer("3 warnings trigger an automatic 1h timeout")
                .timestamp(Instant.now())
                .build());
    }

    private void handleClearWarnings(CommandContext context) {
        var target = context.argUser("user").orElseThrow();
        var removed = store.clearWarnings(context.spaceId(), target);

        var embed = Embed.builder()
                .title("🧹 Warnings Cleared")
                .description("Cleared **" + removed + "** warning(s) for <@" + target + ">.")
                .color(Embed.COLOR_SUCCESS)
                .field("Moderator", "<@" + context.userId() + ">", true)
                .timestamp(Instant.now())
                .build();

        context.replyEmbed(embed);
        audit.log(context.spaceId(), embed);
    }

    private void handleTimeout(CommandContext context) {
        var target = context.argUser("user").orElseThrow();
        var duration = context.argDuration("duration").orElseThrow();
        var reason = context.argString("reason", "No reason provided");

        rest.timeoutMember(context.spaceId(), target, duration, reason);

        var embed = Embed.builder()
                .title("⏳ Member Timed Out")
                .description("<@" + target + "> has been timed out for `" + DurationParser.format(duration) + "`.")
                .color(Embed.COLOR_WARNING)
                .field("Reason", reason, false)
                .field("Moderator", "<@" + context.userId() + ">", true)
                .timestamp(Instant.now())
                .build();

        context.replyEmbed(embed);
        audit.log(context.spaceId(), embed);
    }

    private void handleKick(CommandContext context) {
        var target = context.argUser("user").orElseThrow();
        var reason = context.argString("reason", "No reason provided");

        rest.kickMember(context.spaceId(), target, reason);

        var embed = Embed.builder()
                .title("👢 Member Kicked")
                .description("<@" + target + "> was kicked from the space.")
                .color(Embed.COLOR_DANGER)
                .field("Reason", reason, false)
                .field("Moderator", "<@" + context.userId() + ">", true)
                .timestamp(Instant.now())
                .build();

        context.replyEmbed(embed);
        audit.log(context.spaceId(), embed);
    }

    private void handleBan(CommandContext context) {
        var target = context.argUser("user").orElseThrow();
        var reason = context.argString("reason", "No reason provided");

        rest.banMember(context.spaceId(), target, reason, 1);

        var embed = Embed.builder()
                .title("🔨 Member Banned")
                .description("<@" + target + "> was banned from the space.")
                .color(Embed.COLOR_DANGER)
                .field("Reason", reason, false)
                .field("Moderator", "<@" + context.userId() + ">", true)
                .timestamp(Instant.now())
                .build();

        context.replyEmbed(embed);
        audit.log(context.spaceId(), embed);
    }

    private void handlePurge(CommandContext context) {
        var requested = context.argInt("count", 10);
        var count = Math.max(1, Math.min(MAX_PURGE, requested));

        var page = rest.getMessages(context.spaceId(), context.channelId(), count);
        var ids = new ArrayList<String>();
        for (var message : page.path("messages")) {
            var id = message.path("id").asString("");
            if (!id.isEmpty()) {
                ids.add(id);
            }
        }

        rest.bulkDelete(context.spaceId(), context.channelId(), ids);

        var embed = Embed.builder()
                .title("🗑️ Messages Purged")
                .description("Deleted **" + ids.size() + "** message(s) in <#" + context.channelId() + ">.")
                .color(Embed.COLOR_INFO)
                .field("Moderator", "<@" + context.userId() + ">", true)
                .timestamp(Instant.now())
                .build();

        context.reply(MessageCreate.builder().embed(embed).ephemeral(true).build());
        audit.log(context.spaceId(), embed);
    }

    private void handleTempRole(CommandContext context) {
        var target = context.argUser("user").orElseThrow();
        var roleQuery = context.argRole("role").orElseThrow();
        var duration = context.argDuration("duration").orElseThrow();

        var roleId = resolveRoleId(context.spaceId(), roleQuery);
        rest.assignRole(context.spaceId(), target, roleId, duration);
        cache.invalidate(context.spaceId());

        var embed = Embed.builder()
                .title("⏱️ Temporary Role Assigned")
                .description("Assigned role `" + roleQuery + "` to <@" + target + "> for `" + DurationParser.format(duration) + "`.")
                .color(Embed.COLOR_INFO)
                .field("Moderator", "<@" + context.userId() + ">", true)
                .timestamp(Instant.now())
                .build();

        context.replyEmbed(embed);
        audit.log(context.spaceId(), embed);
    }

    private void handleVoiceMove(CommandContext context) {
        var userOpt = context.argUser("user");
        var channelOpt = context.argChannel("channel");

        if (userOpt.isEmpty() || channelOpt.isEmpty()) {
            var modal = Modal.builder(MODAL_VOICE_MOVE, "Mitglieder im Sprachkanal verschieben")
                    .description("Wähle ein oder mehrere aktive Sprach-Mitglieder und den Ziel-Sprachkanal.")
                    .submitLabel("Ausführen")
                    .field(ModalField.userSelect("users", "Mitglied(er)")
                            .minValues(1)
                            .maxValues(10)
                            .required(true)
                            .placeholder("Mitglieder auswählen…"))
                    .field(ModalField.channelSelect("channel", "Ziel-Sprachkanal")
                            .channelTypes(ChannelType.VOICE)
                            .placeholder("Sprachkanal wählen…"))
                    .field(ModalField.toggle("disconnect", "Stattdessen aus Sprachkanal trennen")
                            .defaultValue(false))
                    .build();
            context.openModal(modal);
            return;
        }

        var target = userOpt.get();
        var channelId = resolveChannelId(context.spaceId(), channelOpt.get());
        var result = rest.moveVoiceMember(context.spaceId(), target, channelId);
        var resolvedTarget = result.path("targetChannelId").asString(channelId);

        var embed = Embed.builder()
                .title("🔊 Member Moved")
                .description("Moved <@" + target + "> to <#" + resolvedTarget + ">.")
                .color(Embed.COLOR_INFO)
                .field("Moderator", "<@" + context.userId() + ">", true)
                .timestamp(Instant.now())
                .build();

        context.replyEmbed(embed);
        audit.log(context.spaceId(), embed);
    }

    private void handleVoiceDisconnect(CommandContext context) {
        var target = context.argUser("user").orElseThrow();
        rest.disconnectVoiceMember(context.spaceId(), target);

        var embed = Embed.builder()
                .title("🔇 Member Disconnected")
                .description("Disconnected <@" + target + "> from voice.")
                .color(Embed.COLOR_WARNING)
                .field("Moderator", "<@" + context.userId() + ">", true)
                .timestamp(Instant.now())
                .build();

        context.replyEmbed(embed);
        audit.log(context.spaceId(), embed);
    }

    private void onModalSubmit(ModalSubmitEvent event) {
        if (!MODAL_VOICE_MOVE.equals(event.customId())) {
            return;
        }

        if (!cache.hasPermission(event.spaceId(), event.userId(), "moveMembers") && !audit.isStaff(event.spaceId(), event.userId())) {
            rest.sendNotice(event.spaceId(), event.userId(), "Keine Berechtigung", "Dir fehlt die Berechtigung moveMembers.", "error", null);
            return;
        }

        var users = event.userIds("users");
        var disconnect = event.bool("disconnect");
        var channelId = event.firstValue("channel").orElse("");

        if (users.isEmpty()) {
            rest.sendNotice(event.spaceId(), event.userId(), "Fehler", "Keine Mitglieder ausgewählt.", "error", null);
            return;
        }
        if (!disconnect && channelId.isBlank()) {
            rest.sendNotice(event.spaceId(), event.userId(), "Fehler", "Bitte einen Ziel-Sprachkanal wählen oder Trennen aktivieren.", "error", null);
            return;
        }

        var moved = 0;
        var failed = 0;

        for (var targetUser : users) {
            try {
                if (disconnect) {
                    rest.disconnectVoiceMember(event.spaceId(), targetUser);
                } else {
                    rest.moveVoiceMember(event.spaceId(), targetUser, channelId);
                }
                moved++;
            } catch (RuntimeException exception) {
                failed++;
                LOGGER.debug("Voice move failed for {}: {}", targetUser, exception.getMessage());
            }
        }

        var verb = disconnect ? "getrennt" : "in <#" + channelId + "> verschoben";
        var summary = moved + " Mitglied(er) " + verb + (failed > 0 ? " (" + failed + " nicht im Sprachkanal)" : ".");
        rest.sendNotice(event.spaceId(), event.userId(), "Sprachkanal-Aktion", summary, moved > 0 ? "success" : "warning", null);

        if (moved > 0) {
            audit.log(event.spaceId(), Embed.builder()
                    .title(disconnect ? "🔇 Bulk Voice Disconnect" : "🔊 Bulk Voice Move")
                    .description(summary)
                    .color(disconnect ? Embed.COLOR_WARNING : Embed.COLOR_INFO)
                    .field("Moderator", "<@" + event.userId() + ">", true)
                    .timestamp(Instant.now())
                    .build());
        }
    }

    private String resolveChannelId(String spaceId, String query) {
        try {
            return cache.space(spaceId).findChannelByNameOrId(query).map(SpaceCache.ChannelInfo::id).orElse(query);
        } catch (RuntimeException ignored) {
            return query;
        }
    }

    private void handleAutoModViolation(AutoMod.Violation violation) {
        try {
            if (violation.messageId() != null && !violation.messageId().isBlank()) {
                rest.deleteMessage(violation.spaceId(), violation.channelId(), violation.messageId());
            }
        } catch (RuntimeException exception) {
            LOGGER.debug("AutoMod could not delete message {}: {}", violation.messageId(), exception.getMessage());
        }

        var title = switch (violation.rule()) {
            case SPAM_FLOOD -> "🛡️ AutoMod: Flood Detected";
            case EXTERNAL_INVITE -> "🛡️ AutoMod: External Invite Blocked";
        };
        var color = switch (violation.rule()) {
            case SPAM_FLOOD -> Embed.COLOR_WARNING;
            case EXTERNAL_INVITE -> Embed.COLOR_DANGER;
        };

        var auditEmbed = Embed.builder()
                .title(title)
                .description(violation.detail())
                .color(color)
                .field("Member", "<@" + violation.userId() + ">", true)
                .field("Channel", "<#" + violation.channelId() + ">", true)
                .timestamp(Instant.now())
                .build();

        audit.log(violation.spaceId(), auditEmbed);

        try {
            rest.sendMessage(violation.spaceId(), violation.channelId(), MessageCreate.builder()
                    .content("<@" + violation.userId() + "> " + violation.detail())
                    .ephemeral(true)
                    .build());
        } catch (RuntimeException ignored) {
            // Non-fatal notice failure.
        }
    }

    private String resolveRoleId(String spaceId, String query) {
        try {
            return cache.space(spaceId).findRoleByNameOrId(query).map(SpaceCache.RoleInfo::id).orElse(query);
        } catch (RuntimeException ignored) {
            return query;
        }
    }
}
