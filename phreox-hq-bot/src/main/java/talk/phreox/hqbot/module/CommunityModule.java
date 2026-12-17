package talk.phreox.hqbot.module;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import talk.phreox.bot.automation.BotScheduler;
import talk.phreox.bot.automation.SpaceCache;
import talk.phreox.bot.client.PhreoxRestClient;
import talk.phreox.bot.command.CommandContext;
import talk.phreox.bot.command.CommandManager;
import talk.phreox.bot.command.CommandOption;
import talk.phreox.bot.command.CommandSpec;
import talk.phreox.bot.event.ButtonClickEvent;
import talk.phreox.bot.event.EventBus;
import talk.phreox.bot.message.Embed;
import talk.phreox.bot.message.MessageCreate;
import talk.phreox.bot.message.MessageEdit;
import talk.phreox.hqbot.IgnisConfig;
import talk.phreox.hqbot.store.WarningStore;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * Community & utility commands for Phreox HQ: live {@code /status}, {@code /release}, {@code /news},
 * scheduled release watcher, interactive button {@code /poll}, {@code /embed}, {@code /search},
 * {@code /serverinfo}, {@code /userinfo}, and {@code /volt}.
 */
public final class CommunityModule {

    private static final Logger LOGGER = LoggerFactory.getLogger(CommunityModule.class);
    private static final String POLL_BUTTON_PREFIX = "ignis:poll:";
    private static final Duration RELEASE_POLL_INTERVAL = Duration.ofMinutes(10);

    private final IgnisConfig config;
    private final PhreoxRestClient rest;
    private final SpaceCache cache;
    private final WarningStore store;

    public CommunityModule(IgnisConfig config, PhreoxRestClient rest, SpaceCache cache, WarningStore store) {
        this.config = config;
        this.rest = rest;
        this.cache = cache;
        this.store = store;
    }

    public void register(EventBus bus, CommandManager commands, BotScheduler scheduler) {
        bus.on(ButtonClickEvent.class, this::onPollVote);

        commands.register(CommandSpec.builder("status")
                .description("Show live Phreox service health and cluster nodes")
                .category("Community")
                .cooldown(Duration.ofSeconds(5))
                .handler(this::handleStatus)
                .build());

        commands.register(CommandSpec.builder("release")
                .description("Fetch the latest Phreox release build")
                .category("Community")
                .option(CommandOption.string("channel", "Release channel (release, beta, alpha, dev)", false))
                .handler(this::handleRelease)
                .build());

        commands.register(CommandSpec.builder("news")
                .description("Show the latest official Phreox news posts")
                .category("Community")
                .handler(this::handleNews)
                .build());

        commands.register(CommandSpec.builder("poll")
                .description("Create a live interactive poll: question | opt1 | opt2 [| ...]")
                .category("Community")
                .cooldown(Duration.ofSeconds(5))
                .option(CommandOption.string("spec", "question | opt1 | opt2 [| ...]", true))
                .handler(this::handlePoll)
                .build());

        commands.register(CommandSpec.builder("embed")
                .description("Build and post a custom embed: title | description [| #hexcolor]")
                .category("Community")
                .requirePermission("manageMessages")
                .option(CommandOption.string("spec", "title | description [| #hexcolor]", true))
                .handler(this::handleEmbed)
                .build());

        commands.register(CommandSpec.builder("search")
                .description("Search space messages matching a query")
                .category("Community")
                .cooldown(Duration.ofSeconds(3))
                .option(CommandOption.string("query", "Search text", true))
                .handler(this::handleSearch)
                .build());

        commands.register(CommandSpec.builder("serverinfo")
                .description("Display Phreox HQ space statistics and Volt level")
                .category("Community")
                .aliases("spaceinfo")
                .handler(this::handleServerInfo)
                .build());

        commands.register(CommandSpec.builder("userinfo")
                .description("Display member profile, roles, and warning summary")
                .category("Community")
                .option(CommandOption.user("user", "Target member (defaults to you)", false))
                .handler(this::handleUserInfo)
                .build());

        commands.register(CommandSpec.builder("volt")
                .description("Show this space's current Volt count and level")
                .category("Community")
                .handler(this::handleVolt)
                .build());

        if (scheduler != null && !config.announcementsChannelId().isEmpty() && !config.hqSpaceId().isEmpty()) {
            scheduler.every(Duration.ofSeconds(30), RELEASE_POLL_INTERVAL, this::checkNewRelease);
        }
    }

    private void handleStatus(CommandContext context) {
        var started = System.nanoTime();
        var data = rest.clusterHealth();
        var latencyMs = Math.max(1L, (System.nanoTime() - started) / 1_000_000L);

        var health = data.path("health");
        var status = health.path("status").asString("UP");
        var version = health.path("version").asString("unknown");
        var embed = Embed.builder()
                .title("🟢 Phreox Service Status")
                .description("Live telemetry from `" + config.serviceUrl() + "`")
                .color(Embed.COLOR_SUCCESS)
                .field("Service", status, true)
                .field("Version", "`" + version + "`", true)
                .field("Latency", latencyMs + " ms", true);

        var cluster = data.path("cluster");
        if (cluster.path("enabled").asBoolean(false) && cluster.path("nodes").isArray()) {
            var lines = new StringBuilder();
            for (var node : cluster.path("nodes")) {
                if (!lines.isEmpty()) {
                    lines.append('\n');
                }
                var icon = node.path("healthy").asBoolean(false) ? "🟢" : "🔴";
                lines.append(icon).append(" `").append(node.path("url").asString("node")).append("` — streams: ")
                        .append(node.path("streams").asInt(0)).append(", lag: ").append(node.path("lag").asLong(0));
            }
            if (!lines.isEmpty()) {
                embed.field("Cluster Nodes (" + cluster.path("nodes").size() + ")", lines.toString(), false);
            }
        }

        context.replyEmbed(embed.footer("Ignis Telemetry").timestamp(Instant.now()).build());
    }

    private void handleRelease(CommandContext context) {
        var channel = context.argString("channel", "release");
        var release = rest.latestRelease(channel);

        if (!release.path("available").asBoolean(false)) {
            context.replyEmbed(Embed.builder()
                    .title("📦 Phreox Releases")
                    .description("No release build is currently listed for channel `" + channel + "`.")
                    .color(Embed.COLOR_WARNING)
                    .build());
            return;
        }

        context.replyEmbed(buildReleaseEmbed(channel, release));
    }

    private void handleNews(CommandContext context) {
        var news = rest.listNews();
        if (!news.isArray() || news.isEmpty()) {
            context.replyEmbed(Embed.builder()
                    .title("📰 Phreox News")
                    .description("No news posts have been published yet.")
                    .color(Embed.COLOR_INFO)
                    .build());
            return;
        }

        var embed = Embed.builder()
                .title("📰 Latest Phreox News")
                .color(Embed.COLOR_EMBER)
                .timestamp(Instant.now());

        var count = Math.min(5, news.size());
        for (int index = 0; index < count; index++) {
            var item = news.get(index);
            var title = item.path("title").asString("Untitled");
            var body = item.path("body").asString(item.path("summary").asString(""));
            if (body.length() > 180) {
                body = body.substring(0, 177) + "...";
            }
            embed.field(title, body.isBlank() ? "Read in the Phreox app." : body, false);
        }

        context.replyEmbed(embed.footer("Showing latest " + count + " news posts").build());
    }

    private void handlePoll(CommandContext context) {
        var spec = context.argString("spec", context.rawArgs());
        var parts = Arrays.stream(spec.split("\\|"))
                .map(String::strip)
                .filter(part -> !part.isEmpty())
                .toList();

        if (parts.size() < 3) {
            context.replyEmbed(Embed.builder()
                    .title("Invalid Poll Syntax")
                    .description("Usage: `" + config.prefix() + "poll Question | Option 1 | Option 2 [| Option 3 ...]` (2 to 5 options)")
                    .color(Embed.COLOR_WARNING)
                    .build());
            return;
        }

        var question = parts.getFirst();
        var options = parts.subList(1, Math.min(parts.size(), 6));
        var poll = store.createPoll(context.spaceId(), context.channelId(), "", question, options);

        var message = MessageCreate.builder()
                .embed(poll.toEmbed())
                .row(poll.toActionRow())
                .build();

        if (rest != null) {
            var sent = rest.sendMessage(context.spaceId(), context.channelId(), message);
            var messageId = sent.path("id").asString("");
            if (!messageId.isEmpty()) {
                store.attachPollMessageId(poll.id(), messageId);
            }
            return;
        }

        context.reply(message);
    }

    private void onPollVote(ButtonClickEvent event) {
        var customId = event.customId();
        if (customId == null || !customId.startsWith(POLL_BUTTON_PREFIX)) {
            return;
        }

        var remainder = customId.substring(POLL_BUTTON_PREFIX.length());
        var separator = remainder.lastIndexOf(':');
        if (separator <= 0 || separator >= remainder.length() - 1) {
            return;
        }

        var pollId = remainder.substring(0, separator);
        int optionIndex;
        try {
            optionIndex = Integer.parseInt(remainder.substring(separator + 1));
        } catch (NumberFormatException ignored) {
            return;
        }

        var updated = store.vote(pollId, event.userId(), optionIndex);
        if (updated.isEmpty()) {
            return;
        }

        var poll = updated.get();
        var targetMessageId = event.messageId() != null && !event.messageId().isBlank() ? event.messageId() : poll.messageId();
        if (targetMessageId == null || targetMessageId.isBlank()) {
            return;
        }

        try {
            rest.editMessage(event.spaceId(), event.channelId(), targetMessageId, MessageEdit.builder()
                    .embed(poll.toEmbed())
                    .row(poll.toActionRow())
                    .build());
        } catch (RuntimeException exception) {
            LOGGER.warn("Failed to update live poll {}: {}", pollId, exception.getMessage());
        }
    }

    private void handleEmbed(CommandContext context) {
        var spec = context.argString("spec", context.rawArgs());
        var parts = Arrays.stream(spec.split("\\|")).map(String::strip).toList();

        if (parts.size() < 2 || parts.get(0).isEmpty() || parts.get(1).isEmpty()) {
            context.replyEmbed(Embed.builder()
                    .title("Invalid Embed Syntax")
                    .description("Usage: `" + config.prefix() + "embed Title | Description [| #FF5A1F]`")
                    .color(Embed.COLOR_WARNING)
                    .build());
            return;
        }

        var color = Embed.COLOR_EMBER;
        if (parts.size() >= 3 && !parts.get(2).isBlank()) {
            color = Embed.parseHexColor(parts.get(2));
        }

        context.replyEmbed(Embed.builder()
                .title(parts.get(0))
                .description(parts.get(1))
                .color(color)
                .timestamp(Instant.now())
                .build());
    }

    private void handleSearch(CommandContext context) {
        var query = context.argString("query", context.rawArgs());
        var results = rest.searchMessages(context.spaceId(), query, null, null, 8);
        var items = results.has("results")
                ? results.path("results")
                : (results.has("messages") ? results.path("messages") : results);

        if (!items.isArray() || items.isEmpty()) {
            context.replyEmbed(Embed.builder()
                    .title("🔍 Search: " + query)
                    .description("No matching messages were found.")
                    .color(Embed.COLOR_INFO)
                    .build());
            return;
        }

        var lines = new StringBuilder();
        var shown = Math.min(8, items.size());
        for (int index = 0; index < shown; index++) {
            var item = items.get(index);
            var snippet = item.path("content").asString("");
            if (snippet.length() > 110) {
                snippet = snippet.substring(0, 107) + "...";
            }
            if (!lines.isEmpty()) {
                lines.append('\n');
            }
            lines.append("• <@").append(item.path("senderId").asString("unknown")).append("> in <#")
                    .append(item.path("channelId").asString("")).append(">: ").append(snippet);
        }

        context.replyEmbed(Embed.builder()
                .title("🔍 Search Results (" + shown + ")")
                .description(lines.toString())
                .color(Embed.COLOR_EMBER)
                .footer("Query: " + query)
                .timestamp(Instant.now())
                .build());
    }

    private void handleServerInfo(CommandContext context) {
        var snapshot = cache.space(context.spaceId());

        context.replyEmbed(Embed.builder()
                .title("🔥 " + snapshot.name())
                .description("Official space telemetry snapshot")
                .color(Embed.COLOR_EMBER)
                .field("Space ID", "`" + snapshot.id() + "`", true)
                .field("Owner", "<@" + snapshot.ownerId() + ">", true)
                .field("Members", String.valueOf(snapshot.memberIds().size()), true)
                .field("Channels", String.valueOf(snapshot.channels().size()), true)
                .field("Roles", String.valueOf(snapshot.roles().size()), true)
                .field("Volt", snapshot.volt() + " (Level " + snapshot.level() + ")", true)
                .timestamp(Instant.now())
                .build());
    }

    private void handleUserInfo(CommandContext context) {
        var target = context.argUser("user").orElse(context.userId());
        var warnings = store.warnings(context.spaceId(), target);
        var roleNames = resolveUserRoleNames(context.spaceId(), target);

        context.replyEmbed(Embed.builder()
                .title("👤 Member Info")
                .description("Profile summary for <@" + target + ">")
                .color(Embed.COLOR_INFO)
                .field("Account ID", "`" + target + "`", true)
                .field("Warnings", String.valueOf(warnings.size()), true)
                .field("Roles", roleNames.isEmpty() ? "None" : String.join(", ", roleNames), false)
                .timestamp(Instant.now())
                .build());
    }

    private void handleVolt(CommandContext context) {
        var volt = rest.voltState(context.spaceId());
        var total = volt.path("volt").asInt(volt.path("total").asInt(0));
        var level = volt.path("level").asInt(0);

        context.replyEmbed(Embed.builder()
                .title("⚡ Phreox Volt Status")
                .description("Space power and community perks powered by Volt.")
                .color(Embed.COLOR_EMBER)
                .field("Active Volt", String.valueOf(total), true)
                .field("Volt Level", "Level " + level, true)
                .footer("Thank you for supporting Phreox HQ!")
                .timestamp(Instant.now())
                .build());
    }

    private void checkNewRelease() {
        try {
            var release = rest.latestRelease("release");
            if (!release.path("available").asBoolean(false)) {
                return;
            }

            var version = release.path("version").asString("");
            if (version.isEmpty() || version.equals(store.lastAnnouncedRelease())) {
                return;
            }

            store.setLastAnnouncedRelease(version);
            rest.sendMessage(config.hqSpaceId(), config.announcementsChannelId(), MessageCreate.builder()
                    .content("🚀 **New Phreox release `" + version + "` is live!**")
                    .embed(buildReleaseEmbed("release", release))
                    .build());
        } catch (RuntimeException exception) {
            LOGGER.debug("Scheduled release check failed: {}", exception.getMessage());
        }
    }

    private Embed buildReleaseEmbed(String channel, JsonNode release) {
        var version = release.path("version").asString("unknown");
        var file = release.path("file").asString("");
        var sha = release.path("sha256").asString("");
        var url = release.path("url").asString("");

        var embed = Embed.builder()
                .title("🚀 Phreox " + version + " (" + channel + ")")
                .description("Latest build available from the Phreox release service.")
                .color(Embed.COLOR_EMBER)
                .field("Version", "`" + version + "`", true)
                .field("Channel", "`" + channel + "`", true);

        if (!file.isEmpty()) {
            embed.field("Artifact", "`" + file + "`", false);
        }
        if (!sha.isEmpty()) {
            embed.field("SHA-256", "`" + sha + "`", false);
        }
        if (!url.isEmpty()) {
            embed.field("Download", config.serviceUrl().replaceAll("/+$", "") + url, false);
        }

        return embed.footer("Phreox Release Tracker").timestamp(Instant.now()).build();
    }

    private List<String> resolveUserRoleNames(String spaceId, String userId) {
        try {
            var snapshot = cache.space(spaceId);
            var roleIds = snapshot.memberRoles().getOrDefault(userId, List.of());
            return snapshot.roles().stream()
                    .filter(role -> roleIds.contains(role.id()))
                    .map(SpaceCache.RoleInfo::name)
                    .toList();
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }
}
