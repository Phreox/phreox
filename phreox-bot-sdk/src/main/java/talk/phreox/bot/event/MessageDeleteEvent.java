package talk.phreox.bot.event;

/**
 * Fired when a message is deleted from a channel.
 */
public record MessageDeleteEvent(String spaceId, String channelId, String messageId) implements BotEvent {
}
