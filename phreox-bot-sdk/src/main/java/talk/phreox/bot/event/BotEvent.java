package talk.phreox.bot.event;

/**
 * Sealed root of all gateway events dispatched through {@link EventBus}.
 */
public sealed interface BotEvent permits
        ReadyEvent,
        MessageCreateEvent,
        MessageEditEvent,
        MessageDeleteEvent,
        MemberJoinEvent,
        MemberLeaveEvent,
        VoiceStateEvent,
        SpaceUpdateEvent,
        VoltEvent,
        CommandEvent,
        ButtonClickEvent,
        SelectMenuEvent,
        ModalSubmitEvent,
        NewsEvent,
        PresenceEvent {
}
