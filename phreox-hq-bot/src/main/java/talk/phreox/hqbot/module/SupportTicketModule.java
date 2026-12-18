package talk.phreox.hqbot.module;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import talk.phreox.bot.client.PhreoxRestClient;
import talk.phreox.bot.command.CommandContext;
import talk.phreox.bot.command.CommandManager;
import talk.phreox.bot.command.CommandSpec;
import talk.phreox.bot.command.DurationParser;
import talk.phreox.bot.event.ButtonClickEvent;
import talk.phreox.bot.event.EventBus;
import talk.phreox.bot.event.ModalSubmitEvent;
import talk.phreox.bot.message.Button;
import talk.phreox.bot.message.ChannelType;
import talk.phreox.bot.message.Embed;
import talk.phreox.bot.message.MessageCreate;
import talk.phreox.bot.message.Modal;
import talk.phreox.bot.message.ModalField;
import talk.phreox.hqbot.store.WarningStore;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Interactive support & bug report ticket workflow backed by private temporary Phreox channels.
 */
public final class SupportTicketModule {

    public static final String BUTTON_OPEN = "ignis:ticket:open";
    public static final String BUTTON_OPEN_FORM = "ignis:ticket:open_form";
    public static final String BUTTON_CLOSE = "ignis:ticket:close";
    public static final String MODAL_TICKET = "ignis:modal:ticket";

    private static final Logger LOGGER = LoggerFactory.getLogger(SupportTicketModule.class);

    private final PhreoxRestClient rest;
    private final WarningStore store;
    private final AuditLogger audit;

    public SupportTicketModule(PhreoxRestClient rest, WarningStore store, AuditLogger audit) {
        this.rest = rest;
        this.store = store;
        this.audit = audit;
    }

    public void register(EventBus bus, CommandManager commands) {
        bus.on(ButtonClickEvent.class, this::onButtonClick);
        bus.on(ModalSubmitEvent.class, this::onModalSubmit);

        commands.register(CommandSpec.builder("ticketpanel")
                .description("Post the interactive Support & Bug Report ticket panel")
                .category("Support")
                .requirePermission("manageChannels")
                .handler(this::handleTicketPanel)
                .build());

        commands.register(CommandSpec.builder("ticket")
                .description("Open a structured Support / Bug Report modal form")
                .category("Support")
                .handler(context -> context.openModal(buildTicketModal()))
                .build());
    }

    public Modal buildTicketModal() {
        return Modal.builder(MODAL_TICKET, "Support-Ticket erstellen")
                .description("Beschreibe dein Anliegen strukturiert, damit das Team sofort helfen kann.")
                .icon("mdi:lifebuoy")
                .accentColor("#ff6b2c")
                .submitLabel("Ticket eröffnen")
                .size(Modal.Size.MD)
                .field(ModalField.select("category", "Kategorie")
                        .required()
                        .option("Bug Report", "bug", "Fehler in Desktop, Web oder Mobile melden")
                        .option("Account & Sicherheit", "account", "Login, Passkeys, 2FA oder Profil")
                        .option("Space & Moderation", "space", "Fragen zu Spaces, Rollen oder Bots")
                        .option("Feature-Wunsch", "feature", "Ideen für Phreox vorschlagen"))
                .field(ModalField.slider("priority", "Dringlichkeit", 1, 5)
                        .step(1)
                        .integer(true)
                        .unit("/5")
                        .defaultValue(3))
                .field(ModalField.text("subject", "Betreff")
                        .placeholder("Kurze Zusammenfassung…")
                        .minLength(3)
                        .maxLength(100)
                        .required())
                .field(ModalField.paragraph("details", "Ausführliche Beschreibung")
                        .placeholder("Plattform, Version, Schritte zum Reproduzieren…")
                        .minLength(10)
                        .maxLength(2000)
                        .required())
                .field(ModalField.channelSelect("relatedChannel", "Betroffener Kanal (optional)")
                        .channelTypes(ChannelType.TEXT, ChannelType.VOICE, ChannelType.FORUM)
                        .maxValues(1))
                .field(ModalField.userSelect("involvedUser", "Beteiligter Nutzer (optional)")
                        .maxValues(1))
                .build();
    }

    public MessageCreate buildTicketPanelMessage() {
        var embed = Embed.builder()
                .title("🎫 Phreox HQ Support & Bug Reports")
                .description("Need help with Phreox, account issues, or want to report a bug?\n"
                        + "Click the button below to open a **private support channel** with the Phreox team.")
                .color(Embed.COLOR_EMBER)
                .field("Helpful Details to Include", "• Platform & OS version\n• Phreox build/channel (release/dev)\n• Steps to reproduce", false)
                .footer("Ignis Support Desk")
                .timestamp(Instant.now())
                .build();

        return MessageCreate.builder()
                .embed(embed)
                .row(
                        Button.primary(BUTTON_OPEN_FORM, "Open Ticket Form").withEmoji("📝"),
                        Button.secondary(BUTTON_OPEN, "Quick Open Ticket").withEmoji("🎫")
                )
                .build();
    }

    private void handleTicketPanel(CommandContext context) {
        context.reply(buildTicketPanelMessage());
    }

    private void onButtonClick(ButtonClickEvent event) {
        if (BUTTON_OPEN_FORM.equals(event.customId())) {
            rest.openModal(event.spaceId(), event.channelId(), event.userId(), event.interactionId(), buildTicketModal());
            return;
        }
        if (BUTTON_OPEN.equals(event.customId())) {
            openTicket(event.spaceId(), event.channelId(), event.userId(), null, null, null, null, null, null);
            return;
        }
        if (BUTTON_CLOSE.equals(event.customId())) {
            closeTicket(event);
        }
    }

    private void onModalSubmit(ModalSubmitEvent event) {
        if (!MODAL_TICKET.equals(event.customId())) {
            return;
        }
        openTicket(
                event.spaceId(),
                event.channelId(),
                event.userId(),
                event.firstValue("category").orElse("support"),
                event.integer("priority").isPresent() ? event.integer("priority").getAsLong() + "/5" : null,
                event.text("subject", ""),
                event.text("details", ""),
                event.firstValue("relatedChannel").orElse(null),
                event.firstValue("involvedUser").orElse(null)
        );
    }

    private void openTicket(
            String spaceId,
            String originChannelId,
            String userId,
            String category,
            String priority,
            String subject,
            String details,
            String relatedChannel,
            String involvedUser
    ) {
        var existing = store.findOpenTicketByUser(spaceId, userId);
        if (existing.isPresent()) {
            rest.sendNotice(spaceId, userId, "Offenes Ticket", "Du hast bereits ein offenes Ticket: <#" + existing.get().channelId() + ">.", "warning", null);
            return;
        }

        try {
            var shortUser = userId.length() > 6 ? userId.substring(0, 6) : userId;
            var created = rest.createChannel(
                    spaceId,
                    "ticket-" + shortUser.toLowerCase(),
                    "text",
                    null,
                    true,
                    true,
                    List.of(userId)
            );
            var ticketChannelId = created.path("id").asString("");
            if (ticketChannelId.isEmpty()) {
                LOGGER.warn("Channel creation response lacked an id: {}", created);
                return;
            }

            var ticket = store.createTicket(spaceId, ticketChannelId, userId);
            var welcomeBuilder = Embed.builder()
                    .title("🎫 Support Ticket #" + ticket.id() + (subject != null && !subject.isBlank() ? " — " + subject : ""))
                    .description("Hello <@" + userId + ">! A Phreox team member will assist you shortly.\n"
                            + (details != null && !details.isBlank() ? "\n" + details : "Please describe your question or bug report clearly. Click **Close Ticket** once resolved."))
                    .color(Embed.COLOR_EMBER)
                    .footer("Ticket ID: " + ticket.id())
                    .timestamp(Instant.now());
            if (category != null && !category.isBlank()) {
                welcomeBuilder.field("Kategorie", category, true);
            }
            if (priority != null && !priority.isBlank()) {
                welcomeBuilder.field("Dringlichkeit", priority, true);
            }
            if (relatedChannel != null && !relatedChannel.isBlank()) {
                welcomeBuilder.field("Betroffener Kanal", "<#" + relatedChannel + ">", true);
            }
            if (involvedUser != null && !involvedUser.isBlank()) {
                welcomeBuilder.field("Beteiligter Nutzer", "<@" + involvedUser + ">", true);
            }

            rest.sendMessage(spaceId, ticketChannelId, MessageCreate.builder()
                    .embed(welcomeBuilder.build())
                    .row(Button.danger(BUTTON_CLOSE, "Close Ticket").withEmoji("🔒"))
                    .build());

            if (originChannelId != null && !originChannelId.isBlank()) {
                rest.sendMessage(spaceId, originChannelId, MessageCreate.builder()
                        .content("Created your private support ticket: <#" + ticketChannelId + ">.")
                        .ephemeral(true)
                        .build());
            }
            rest.sendNotice(spaceId, userId, "Ticket erstellt", "Dein privates Ticket <#" + ticketChannelId + "> ist bereit.", "success", null);

            audit.log(spaceId, Embed.builder()
                    .title("🎫 Ticket Opened")
                    .description("Ticket `#" + ticket.id() + "` opened in <#" + ticketChannelId + ">.")
                    .color(Embed.COLOR_INFO)
                    .field("Opened By", "<@" + userId + ">", true)
                    .timestamp(Instant.now())
                    .build());
        } catch (RuntimeException exception) {
            LOGGER.warn("Failed to open support ticket for {}: {}", userId, exception.getMessage());
        }
    }

    private void closeTicket(ButtonClickEvent event) {
        var existing = store.findTicketByChannel(event.channelId());
        if (existing.isEmpty() || !existing.get().isOpen()) {
            return;
        }

        var openTicket = existing.get();
        var allowed = event.userId().equals(openTicket.openerId()) || audit.isStaff(event.spaceId(), event.userId());
        if (!allowed) {
            try {
                rest.sendMessage(event.spaceId(), event.channelId(), MessageCreate.builder()
                        .content("Only the ticket opener or staff may close this ticket.")
                        .ephemeral(true)
                        .build());
            } catch (RuntimeException exception) {
                LOGGER.debug("Failed to notify unauthorized ticket close attempt by {}: {}", event.userId(), exception.getMessage());
            }
            return;
        }

        var closed = store.closeTicket(event.channelId());
        if (closed.isEmpty()) {
            return;
        }

        var ticket = closed.get();
        var openDuration = Duration.between(ticket.createdAt(), ticket.closedAt());

        audit.log(event.spaceId(), Embed.builder()
                .title("🔒 Ticket Closed")
                .description("Support ticket `#" + ticket.id() + "` has been closed and removed.")
                .color(Embed.COLOR_SUCCESS)
                .field("Opened By", "<@" + ticket.openerId() + ">", true)
                .field("Closed By", "<@" + event.userId() + ">", true)
                .field("Duration", DurationParser.format(openDuration), true)
                .timestamp(Instant.now())
                .build());

        try {
            rest.deleteChannel(event.spaceId(), event.channelId());
        } catch (RuntimeException exception) {
            LOGGER.warn("Failed to delete closed ticket channel {}: {}", event.channelId(), exception.getMessage());
        }
    }
}
