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
import talk.phreox.bot.message.Button;
import talk.phreox.bot.message.Embed;
import talk.phreox.bot.message.MessageCreate;
import talk.phreox.hqbot.store.WarningStore;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Interactive support & bug report ticket workflow backed by private temporary Phreox channels.
 */
public final class SupportTicketModule {

    public static final String BUTTON_OPEN = "ignis:ticket:open";
    public static final String BUTTON_CLOSE = "ignis:ticket:close";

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

        commands.register(CommandSpec.builder("ticketpanel")
                .description("Post the interactive Support & Bug Report ticket panel")
                .category("Support")
                .requirePermission("manageChannels")
                .handler(this::handleTicketPanel)
                .build());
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
                .row(Button.primary(BUTTON_OPEN, "Open Support / Bug Report").withEmoji("🎫"))
                .build();
    }

    private void handleTicketPanel(CommandContext context) {
        context.reply(buildTicketPanelMessage());
    }

    private void onButtonClick(ButtonClickEvent event) {
        if (BUTTON_OPEN.equals(event.customId())) {
            openTicket(event);
            return;
        }
        if (BUTTON_CLOSE.equals(event.customId())) {
            closeTicket(event);
        }
    }

    private void openTicket(ButtonClickEvent event) {
        var existing = store.findOpenTicketByUser(event.spaceId(), event.userId());
        if (existing.isPresent()) {
            rest.sendMessage(event.spaceId(), event.channelId(), MessageCreate.builder()
                    .content("You already have an open ticket in <#" + existing.get().channelId() + ">.")
                    .ephemeral(true)
                    .build());
            return;
        }

        try {
            var shortUser = event.userId().length() > 6 ? event.userId().substring(0, 6) : event.userId();
            var created = rest.createChannel(
                    event.spaceId(),
                    "ticket-" + shortUser.toLowerCase(),
                    "text",
                    null,
                    true,
                    true,
                    List.of(event.userId())
            );
            var ticketChannelId = created.path("id").asString("");
            if (ticketChannelId.isEmpty()) {
                LOGGER.warn("Channel creation response lacked an id: {}", created);
                return;
            }

            var ticket = store.createTicket(event.spaceId(), ticketChannelId, event.userId());
            var welcomeCard = Embed.builder()
                    .title("🎫 Support Ticket #" + ticket.id())
                    .description("Hello <@" + event.userId() + ">! A Phreox team member will assist you shortly.\n"
                            + "Please describe your question or bug report clearly. Click **Close Ticket** once resolved.")
                    .color(Embed.COLOR_EMBER)
                    .footer("Ticket ID: " + ticket.id())
                    .timestamp(Instant.now())
                    .build();

            rest.sendMessage(event.spaceId(), ticketChannelId, MessageCreate.builder()
                    .embed(welcomeCard)
                    .row(Button.danger(BUTTON_CLOSE, "Close Ticket").withEmoji("🔒"))
                    .build());

            rest.sendMessage(event.spaceId(), event.channelId(), MessageCreate.builder()
                    .content("Created your private support ticket: <#" + ticketChannelId + ">.")
                    .ephemeral(true)
                    .build());

            audit.log(event.spaceId(), Embed.builder()
                    .title("🎫 Ticket Opened")
                    .description("Ticket `#" + ticket.id() + "` opened in <#" + ticketChannelId + ">.")
                    .color(Embed.COLOR_INFO)
                    .field("Opened By", "<@" + event.userId() + ">", true)
                    .timestamp(Instant.now())
                    .build());
        } catch (RuntimeException exception) {
            LOGGER.warn("Failed to open support ticket for {}: {}", event.userId(), exception.getMessage());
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
