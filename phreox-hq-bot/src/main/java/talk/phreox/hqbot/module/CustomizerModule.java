package talk.phreox.hqbot.module;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import talk.phreox.bot.client.PhreoxRestClient;
import talk.phreox.bot.command.CommandContext;
import talk.phreox.bot.command.CommandManager;
import talk.phreox.bot.command.CommandSpec;
import talk.phreox.bot.event.ButtonClickEvent;
import talk.phreox.bot.event.EventBus;
import talk.phreox.bot.event.ModalSubmitEvent;
import talk.phreox.bot.event.SelectMenuEvent;
import talk.phreox.bot.message.Button;
import talk.phreox.bot.message.ChannelType;
import talk.phreox.bot.message.Embed;
import talk.phreox.bot.message.EntitySelectMenu;
import talk.phreox.bot.message.MessageCreate;
import talk.phreox.bot.message.Modal;
import talk.phreox.bot.message.ModalField;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Interactive Space Customization & Embed Builder showcase powered by Bot Modals and Entity Selects
 * (role, user, channel, and mentionable pickers).
 */
public final class CustomizerModule {

    public static final String SELECT_LOG_CHANNEL = "ignis:setup:log_channel";
    public static final String SELECT_VOICE_HUB = "ignis:setup:voice_hub";
    public static final String SELECT_FORUM_HELP = "ignis:setup:forum_help";
    public static final String SELECT_STAFF_ROLES = "ignis:setup:staff_roles";
    public static final String BUTTON_CONFIG_MODAL = "ignis:setup:open_modal";
    public static final String BUTTON_EMBED_MODAL = "ignis:embed:open_modal";
    public static final String MODAL_CONFIG = "ignis:modal:config";
    public static final String MODAL_EMBED = "ignis:modal:embed";

    private static final Logger LOGGER = LoggerFactory.getLogger(CustomizerModule.class);

    private final PhreoxRestClient rest;
    private final AuditLogger audit;
    private final Map<String, SpaceSettings> settingsBySpace = new ConcurrentHashMap<>();

    public record SpaceSettings(
            String logChannelId,
            String voiceHubId,
            String forumHelpId,
            String staffRoleIds,
            int spamThreshold,
            int maxWarnings,
            boolean autoModEnabled,
            String accentColor
    ) {

        static SpaceSettings defaults() {
            return new SpaceSettings("", "", "", "", 6, 3, true, "#ff6b2c");
        }
    }

    public CustomizerModule(PhreoxRestClient rest, AuditLogger audit) {
        this.rest = rest;
        this.audit = audit;
    }

    public void register(EventBus bus, CommandManager commands) {
        bus.on(ButtonClickEvent.class, this::onButtonClick);
        bus.on(SelectMenuEvent.class, this::onSelectMenu);
        bus.on(ModalSubmitEvent.class, this::onModalSubmit);

        commands.register(CommandSpec.builder("setup")
                .description("Open the interactive Space Customizer dashboard (channel, role & modal controls)")
                .category("Customization")
                .requirePermission("manageServer")
                .handler(this::handleSetup)
                .build());

        commands.register(CommandSpec.builder("embedbuilder")
                .description("Open the interactive Embed Builder modal (channel, role pings, color, markdown)")
                .category("Customization")
                .requirePermission("manageMessages")
                .handler(this::handleEmbedCommand)
                .build());
    }

    public MessageCreate buildSetupPanelMessage() {
        var embed = Embed.builder()
                .title("⚙️ Ignis Space Customizer")
                .description("Configure your space live using **Entity Selects** and **Interactive Modals**.\n"
                        + "Pick channels by type (Text, Voice, Forum), assign staff roles, or open the full settings form below.")
                .color(Embed.COLOR_EMBER)
                .field("Selectable Entities", "• **Log Channel** (Text)\n• **Voice Hub** (Voice)\n• **Help Forum** (Forum)\n• **Staff Roles** (Multi-Select)", false)
                .footer("Ignis Space Customizer")
                .timestamp(Instant.now())
                .build();

        return MessageCreate.builder()
                .embed(embed)
                .row(EntitySelectMenu.channel(SELECT_LOG_CHANNEL)
                        .placeholder("Audit-Log Textkanal wählen…")
                        .channelTypes(ChannelType.TEXT)
                        .build())
                .row(EntitySelectMenu.channel(SELECT_VOICE_HUB)
                        .placeholder("Sprach-Hub (Voice) wählen…")
                        .channelTypes(ChannelType.VOICE)
                        .build())
                .row(EntitySelectMenu.channel(SELECT_FORUM_HELP)
                        .placeholder("Hilfe-Forum wählen…")
                        .channelTypes(ChannelType.FORUM)
                        .build())
                .row(EntitySelectMenu.role(SELECT_STAFF_ROLES)
                        .placeholder("Staff-Rollen wählen (bis zu 5)…")
                        .minValues(1)
                        .maxValues(5)
                        .build())
                .row(
                        Button.primary(BUTTON_CONFIG_MODAL, "Erweiterte Konfiguration").withEmoji("⚙️"),
                        Button.secondary(BUTTON_EMBED_MODAL, "Embed Builder").withEmoji("✨")
                )
                .build();
    }

    public Modal buildConfigModal(String spaceId) {
        var current = settingsBySpace.getOrDefault(spaceId, SpaceSettings.defaults());
        return Modal.builder(MODAL_CONFIG, "Space-Konfiguration (Ignis)")
                .description("Passe AutoMod, Benachrichtigungen, Rollen und Kanäle zentral an.")
                .icon("mdi:tune-variant")
                .accentColor(current.accentColor())
                .submitLabel("Konfiguration speichern")
                .size(Modal.Size.LG)
                .field(ModalField.info("Hinweis", "Alle Auswahlen werden live validiert und sofort für diesen Space übernommen.")
                        .tone("info"))
                .field(ModalField.text("tagline", "Space-Slogan / Willkommenszeile")
                        .placeholder("Willkommen in unserer Community!")
                        .maxLength(120))
                .field(ModalField.slider("spamThreshold", "AutoMod Spam-Schwelle", 2, 20)
                        .step(1)
                        .integer(true)
                        .unit(" Nachr./10s")
                        .defaultValue(current.spamThreshold()))
                .field(ModalField.number("maxWarnings", "Max. Verwarnungen vor Timeout")
                        .min(1)
                        .max(10)
                        .step(1)
                        .integer(true)
                        .defaultValue(current.maxWarnings())
                        .required())
                .field(ModalField.toggle("autoMod", "AutoMod aktivieren")
                        .description("Filtert Spam, Invite-Links und Massen-Erwähnungen automatisch.")
                        .defaultValue(current.autoModEnabled()))
                .divider("Rollen & Kanäle")
                .field(ModalField.roleSelect("staffRoles", "Team- & Moderator-Rollen")
                        .description("Bis zu 5 Rollen mit Zugriff auf Ignis-Moderationsbefehle.")
                        .maxValues(5))
                .field(ModalField.channelSelect("welcomeChannel", "Willkommens- / Ankündigungskanal")
                        .channelTypes(ChannelType.TEXT, ChannelType.ANNOUNCEMENT)
                        .maxValues(1))
                .field(ModalField.userSelect("leadContacts", "Eskalations-Ansprechpartner")
                        .description("Optionale Nutzer für kritische Meldungen.")
                        .maxValues(3))
                .field(ModalField.color("accentColor", "Ignis Embed-Akzentfarbe")
                        .defaultValue(current.accentColor()))
                .build();
    }

    public Modal buildEmbedModal(String defaultChannelId) {
        var channelField = ModalField.channelSelect("targetChannel", "Ziel-Kanal")
                .description("Wähle den Text- oder Ankündigungskanal für das Embed.")
                .channelTypes(ChannelType.TEXT, ChannelType.ANNOUNCEMENT)
                .minValues(1)
                .maxValues(1)
                .required();
        if (defaultChannelId != null && !defaultChannelId.isBlank()) {
            channelField.defaultValues(defaultChannelId);
        }

        return Modal.builder(MODAL_EMBED, "Interaktiver Embed Builder")
                .description("Erstelle formatierte Ankündigungen und Infokarten direkt per Dialog.")
                .icon("mdi:card-text-outline")
                .accentColor("#ff6b2c")
                .submitLabel("Embed veröffentlichen")
                .size(Modal.Size.MD)
                .field(channelField)
                .field(ModalField.text("title", "Titel")
                        .placeholder("z. B. Patch Notes v2.0")
                        .maxLength(120)
                        .required())
                .field(ModalField.paragraph("description", "Inhalt / Beschreibung")
                        .placeholder("Unterstützt **Markdown**, Listen und Links…")
                        .maxLength(2000)
                        .required())
                .field(ModalField.color("color", "Akzentfarbe")
                        .defaultValue("#ff6b2c"))
                .field(ModalField.text("footer", "Fußzeile (optional)")
                        .placeholder("z. B. Phreox Team")
                        .maxLength(80))
                .field(ModalField.roleSelect("pingRoles", "Rollen erwähnen (optional)")
                        .maxValues(3))
                .field(ModalField.toggle("timestamp", "Zeitstempel anzeigen")
                        .defaultValue(true))
                .build();
    }

    private void handleSetup(CommandContext context) {
        context.reply(buildSetupPanelMessage());
    }

    private void handleEmbedCommand(CommandContext context) {
        context.openModal(buildEmbedModal(context.channelId()));
    }

    private void onButtonClick(ButtonClickEvent event) {
        if (BUTTON_CONFIG_MODAL.equals(event.customId())) {
            rest.openModal(event.spaceId(), event.channelId(), event.userId(), event.interactionId(), buildConfigModal(event.spaceId()));
            return;
        }
        if (BUTTON_EMBED_MODAL.equals(event.customId())) {
            rest.openModal(event.spaceId(), event.channelId(), event.userId(), event.interactionId(), buildEmbedModal(event.channelId()));
        }
    }

    private void onSelectMenu(SelectMenuEvent event) {
        var spaceId = event.spaceId();
        var current = settingsBySpace.getOrDefault(spaceId, SpaceSettings.defaults());

        switch (event.customId()) {
            case SELECT_LOG_CHANNEL -> {
                var channelId = event.values().isEmpty() ? "" : event.values().get(0);
                settingsBySpace.put(spaceId, new SpaceSettings(
                        channelId, current.voiceHubId(), current.forumHelpId(), current.staffRoleIds(),
                        current.spamThreshold(), current.maxWarnings(), current.autoModEnabled(), current.accentColor()));
                rest.sendNotice(spaceId, event.userId(), "Audit-Log", "Log-Kanal auf <#" + channelId + "> gesetzt.", "success", null);
            }
            case SELECT_VOICE_HUB -> {
                var channelId = event.values().isEmpty() ? "" : event.values().get(0);
                settingsBySpace.put(spaceId, new SpaceSettings(
                        current.logChannelId(), channelId, current.forumHelpId(), current.staffRoleIds(),
                        current.spamThreshold(), current.maxWarnings(), current.autoModEnabled(), current.accentColor()));
                rest.sendNotice(spaceId, event.userId(), "Voice-Hub", "Sprach-Hub auf <#" + channelId + "> gesetzt.", "success", null);
            }
            case SELECT_FORUM_HELP -> {
                var channelId = event.values().isEmpty() ? "" : event.values().get(0);
                settingsBySpace.put(spaceId, new SpaceSettings(
                        current.logChannelId(), current.voiceHubId(), channelId, current.staffRoleIds(),
                        current.spamThreshold(), current.maxWarnings(), current.autoModEnabled(), current.accentColor()));
                rest.sendNotice(spaceId, event.userId(), "Hilfe-Forum", "Forum-Kanal auf <#" + channelId + "> gesetzt.", "success", null);
            }
            case SELECT_STAFF_ROLES -> {
                var joined = String.join(",", event.roleIds());
                settingsBySpace.put(spaceId, new SpaceSettings(
                        current.logChannelId(), current.voiceHubId(), current.forumHelpId(), joined,
                        current.spamThreshold(), current.maxWarnings(), current.autoModEnabled(), current.accentColor()));
                rest.sendNotice(spaceId, event.userId(), "Staff-Rollen", event.roleIds().size() + " Rolle(n) gespeichert.", "success", null);
            }
            default -> {
            }
        }
    }

    private void onModalSubmit(ModalSubmitEvent event) {
        if (MODAL_CONFIG.equals(event.customId())) {
            handleConfigSubmit(event);
            return;
        }
        if (MODAL_EMBED.equals(event.customId())) {
            handleEmbedSubmit(event);
        }
    }

    private void handleConfigSubmit(ModalSubmitEvent event) {
        var current = settingsBySpace.getOrDefault(event.spaceId(), SpaceSettings.defaults());
        var spam = (int) event.integer("spamThreshold").orElse(current.spamThreshold());
        var warnings = (int) event.integer("maxWarnings").orElse(current.maxWarnings());
        var autoMod = event.bool("autoMod");
        var accent = event.text("accentColor", current.accentColor());
        var roles = String.join(",", event.roleIds("staffRoles"));
        var welcomeChannel = event.firstValue("welcomeChannel").orElse(current.logChannelId());

        settingsBySpace.put(event.spaceId(), new SpaceSettings(
                welcomeChannel, current.voiceHubId(), current.forumHelpId(), roles.isEmpty() ? current.staffRoleIds() : roles,
                spam, warnings, autoMod, accent));

        rest.sendNotice(event.spaceId(), event.userId(), "Konfiguration gespeichert",
                "AutoMod=" + (autoMod ? "An" : "Aus") + ", Spam-Schwelle=" + spam + ", Max. Warns=" + warnings, "success", null);

        audit.log(event.spaceId(), Embed.builder()
                .title("⚙️ Ignis Konfiguration aktualisiert")
                .description("Geändert durch <@" + event.userId() + ">")
                .color(parseColor(accent, Embed.COLOR_EMBER))
                .field("AutoMod", autoMod ? "Aktiv" : "Deaktiviert", true)
                .field("Spam-Schwelle", spam + " / 10s", true)
                .field("Max. Verwarnungen", String.valueOf(warnings), true)
                .timestamp(Instant.now())
                .build());
    }

    private void handleEmbedSubmit(ModalSubmitEvent event) {
        var targetChannel = event.firstValue("targetChannel").orElse(event.channelId());
        if (targetChannel == null || targetChannel.isBlank()) {
            rest.sendNotice(event.spaceId(), event.userId(), "Fehler", "Kein Ziel-Kanal gewählt.", "error", null);
            return;
        }

        var title = event.text("title", "");
        var desc = event.text("description", "");
        var footer = event.text("footer", "");
        var colorHex = event.text("color", "#ff6b2c");
        var pingRoles = event.roleIds("pingRoles");

        var embedBuilder = Embed.builder()
                .title(title)
                .description(desc)
                .color(parseColor(colorHex, Embed.COLOR_EMBER));
        if (!footer.isBlank()) {
            embedBuilder.footer(footer);
        }
        if (event.bool("timestamp")) {
            embedBuilder.timestamp(Instant.now());
        }

        var msgBuilder = MessageCreate.builder().embed(embedBuilder.build());
        if (!pingRoles.isEmpty()) {
            var mentions = pingRoles.stream().map(id -> "<@&" + id + ">").collect(Collectors.joining(" "));
            msgBuilder.content(mentions);
        }

        try {
            rest.sendMessage(event.spaceId(), targetChannel, msgBuilder.build());
            rest.sendNotice(event.spaceId(), event.userId(), "Embed veröffentlicht", "Gesendet in <#" + targetChannel + ">.", "success", null);
        } catch (RuntimeException exception) {
            LOGGER.warn("Failed to publish custom embed: {}", exception.getMessage());
            rest.sendNotice(event.spaceId(), event.userId(), "Fehler", "Embed konnte nicht gesendet werden.", "error", null);
        }
    }

    private static int parseColor(String hex, int fallback) {
        if (hex == null || hex.isBlank()) {
            return fallback;
        }
        var clean = hex.strip().startsWith("#") ? hex.strip().substring(1) : hex.strip();
        try {
            return Integer.parseInt(clean, 16) & 0xFFFFFF;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
