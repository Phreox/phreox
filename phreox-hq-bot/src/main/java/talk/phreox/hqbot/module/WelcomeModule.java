package talk.phreox.hqbot.module;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import talk.phreox.bot.automation.SpaceCache;
import talk.phreox.bot.client.PhreoxRestClient;
import talk.phreox.bot.command.CommandContext;
import talk.phreox.bot.command.CommandManager;
import talk.phreox.bot.command.CommandSpec;
import talk.phreox.bot.event.ButtonClickEvent;
import talk.phreox.bot.event.EventBus;
import talk.phreox.bot.event.MemberJoinEvent;
import talk.phreox.bot.message.ActionRow;
import talk.phreox.bot.message.Button;
import talk.phreox.bot.message.Embed;
import talk.phreox.bot.message.MessageCreate;
import talk.phreox.hqbot.IgnisConfig;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Welcomes new members to Phreox HQ with branded Ember-orange cards, quick-start buttons,
 * and an interactive self-assignable role panel.
 */
public final class WelcomeModule {

    private static final Logger LOGGER = LoggerFactory.getLogger(WelcomeModule.class);
    private static final String ROLE_BUTTON_PREFIX = "ignis:role:";

    private static final Map<String, String> SELF_ROLES = new LinkedHashMap<>();

    static {
        SELF_ROLES.put("updates-ping", "Updates Ping");
        SELF_ROLES.put("dev-updates", "Dev Updates");
        SELF_ROLES.put("tester-interest", "Tester Interest");
        SELF_ROLES.put("linux", "Linux");
        SELF_ROLES.put("windows", "Windows");
        SELF_ROLES.put("macos", "macOS");
        SELF_ROLES.put("android", "Android");
        SELF_ROLES.put("web", "Web");
    }

    private final IgnisConfig config;
    private final PhreoxRestClient rest;
    private final SpaceCache cache;

    public WelcomeModule(IgnisConfig config, PhreoxRestClient rest, SpaceCache cache) {
        this.config = config;
        this.rest = rest;
        this.cache = cache;
    }

    public void register(EventBus bus, CommandManager commands) {
        bus.on(MemberJoinEvent.class, this::onMemberJoin);
        bus.on(ButtonClickEvent.class, this::onButtonClick);

        commands.register(CommandSpec.builder("rolepanel")
                .description("Post the interactive self-assignable Phreox HQ role panel")
                .category("Welcome")
                .requirePermission("manageRoles")
                .handler(this::handleRolePanel)
                .build());
    }

    public MessageCreate buildWelcomeMessage(String userId) {
        var embed = Embed.builder()
                .title("🔥 Welcome to Phreox HQ!")
                .description("Hey <@" + userId + ">, welcome to the **Phreox HQ — Official Space**!\n"
                        + "Grab your notification & platform roles below, review the community rules, or learn how to join the Tester Program.")
                .color(Embed.COLOR_EMBER)
                .field("Getting Started", "Use the quick-start buttons below or run `" + config.prefix() + "help` to explore Ignis.", false)
                .footer("Ignis • Phreox HQ Official Bot")
                .timestamp(Instant.now())
                .build();

        return MessageCreate.builder()
                .embed(embed)
                .row(
                        Button.primary("ignis:roles", "Choose Roles").withEmoji("🎭"),
                        Button.secondary("ignis:rules", "Rules").withEmoji("📜"),
                        Button.success("ignis:tester-info", "Tester Program").withEmoji("🧪")
                )
                .build();
    }

    public MessageCreate buildRolePanelMessage() {
        var embed = Embed.builder()
                .title("🎭 Phreox HQ Self-Assignable Roles")
                .description("Click any button below to toggle a notification or platform role on your profile.")
                .color(Embed.COLOR_EMBER)
                .field("Notifications & Programs", "• **Updates Ping** — Stable releases & major news\n• **Dev Updates** — Nightly engineering updates\n• **Tester Interest** — Early test builds & feedback", false)
                .field("Platforms", "Show what you run Phreox on: **Linux**, **Windows**, **macOS**, **Android**, or **Web**.", false)
                .footer("Click a button again at any time to remove the role")
                .timestamp(Instant.now())
                .build();

        var rowNotifications = ActionRow.of(
                Button.primary(ROLE_BUTTON_PREFIX + "updates-ping", "Updates Ping").withEmoji("📣"),
                Button.primary(ROLE_BUTTON_PREFIX + "dev-updates", "Dev Updates").withEmoji("🛠️"),
                Button.success(ROLE_BUTTON_PREFIX + "tester-interest", "Tester Interest").withEmoji("🧪")
        );
        var rowPlatforms = ActionRow.of(
                Button.secondary(ROLE_BUTTON_PREFIX + "linux", "Linux").withEmoji("🐧"),
                Button.secondary(ROLE_BUTTON_PREFIX + "windows", "Windows").withEmoji("🪟"),
                Button.secondary(ROLE_BUTTON_PREFIX + "macos", "macOS").withEmoji("🍎"),
                Button.secondary(ROLE_BUTTON_PREFIX + "android", "Android").withEmoji("🤖"),
                Button.secondary(ROLE_BUTTON_PREFIX + "web", "Web").withEmoji("🌐")
        );

        return MessageCreate.builder()
                .embed(embed)
                .row(rowNotifications)
                .row(rowPlatforms)
                .build();
    }

    private void onMemberJoin(MemberJoinEvent event) {
        if (!config.hqSpaceId().isEmpty() && !config.hqSpaceId().equals(event.spaceId())) {
            return;
        }
        var welcomeChannel = config.welcomeChannelId();
        if (welcomeChannel.isEmpty()) {
            return;
        }

        rest.sendMessage(event.spaceId(), welcomeChannel, buildWelcomeMessage(event.userId()));
    }

    private void handleRolePanel(CommandContext context) {
        context.reply(buildRolePanelMessage());
    }

    private void onButtonClick(ButtonClickEvent event) {
        var customId = event.customId();
        if (customId == null || !customId.startsWith("ignis:")) {
            return;
        }

        switch (customId) {
            case "ignis:roles" -> rest.sendMessage(event.spaceId(), event.channelId(), buildRolePanelMessage());
            case "ignis:rules" -> sendRulesInfo(event);
            case "ignis:tester-info" -> sendTesterInfo(event);
            default -> {
                if (customId.startsWith(ROLE_BUTTON_PREFIX)) {
                    toggleRole(event, customId.substring(ROLE_BUTTON_PREFIX.length()));
                }
            }
        }
    }

    private void sendRulesInfo(ButtonClickEvent event) {
        var embed = Embed.builder()
                .title("📜 Phreox HQ Community Rules")
                .description("1. Be respectful and constructive.\n"
                        + "2. No spam, flooding, or unsolicited external invite links.\n"
                        + "3. Keep bug reports and support requests in support tickets.\n"
                        + "4. Protect privacy — never share tokens, passwords, or private data.\n"
                        + "5. Follow staff guidance and Phreox Terms of Service.")
                .color(Embed.COLOR_EMBER)
                .footer("Phreox HQ")
                .build();

        rest.sendMessage(event.spaceId(), event.channelId(), MessageCreate.builder().embed(embed).ephemeral(true).build());
    }

    private void sendTesterInfo(ButtonClickEvent event) {
        var embed = Embed.builder()
                .title("🧪 Phreox Tester Program")
                .description("Want early access to **dev** builds and upcoming Phreox features?\n"
                        + "1. Claim the **Tester Interest** role from the role panel.\n"
                        + "2. Share clear bug reports with OS, build version, and repro steps via Support Tickets.\n"
                        + "3. Active contributors earn the official **Tester** badge unlocking the dev update channel!")
                .color(Embed.COLOR_SUCCESS)
                .footer("Phreox HQ • Tester Program")
                .build();

        rest.sendMessage(event.spaceId(), event.channelId(), MessageCreate.builder().embed(embed).ephemeral(true).build());
    }

    private void toggleRole(ButtonClickEvent event, String slug) {
        var roleName = SELF_ROLES.get(slug);
        if (roleName == null) {
            return;
        }

        try {
            var snapshot = cache.space(event.spaceId());
            var role = snapshot.findRoleByNameOrId(roleName).or(() -> snapshot.findRoleByNameOrId(slug));
            if (role.isEmpty()) {
                rest.sendMessage(event.spaceId(), event.channelId(), MessageCreate.builder()
                        .embed(Embed.builder()
                                .title("Role Not Configured")
                                .description("No role named **" + roleName + "** exists in this space yet.")
                                .color(Embed.COLOR_WARNING)
                                .build())
                        .ephemeral(true)
                        .build());
                return;
            }

            var roleId = role.get().id();
            var assigned = snapshot.memberRoles().getOrDefault(event.userId(), List.of()).contains(roleId);

            if (assigned) {
                rest.removeRole(event.spaceId(), event.userId(), roleId);
                cache.invalidate(event.spaceId());
                rest.sendMessage(event.spaceId(), event.channelId(), MessageCreate.builder()
                        .content("Removed role **" + role.get().name() + "** from <@" + event.userId() + ">.")
                        .ephemeral(true)
                        .build());
                return;
            }

            rest.assignRole(event.spaceId(), event.userId(), roleId, null);
            cache.invalidate(event.spaceId());
            rest.sendMessage(event.spaceId(), event.channelId(), MessageCreate.builder()
                    .content("Assigned role **" + role.get().name() + "** to <@" + event.userId() + ">.")
                    .ephemeral(true)
                    .build());
        } catch (RuntimeException exception) {
            LOGGER.warn("Failed to toggle role '{}' for {}: {}", roleName, event.userId(), exception.getMessage());
        }
    }
}
