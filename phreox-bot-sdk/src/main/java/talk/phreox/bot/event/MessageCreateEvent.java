package talk.phreox.bot.event;

import tools.jackson.databind.JsonNode;

/**
 * Fired when a new message is posted in a channel of a space the bot belongs to.
 */
public record MessageCreateEvent(
        String spaceId,
        String channelId,
        String messageId,
        long seq,
        String senderId,
        String content,
        long createdAt,
        JsonNode raw
) implements BotEvent {
}
