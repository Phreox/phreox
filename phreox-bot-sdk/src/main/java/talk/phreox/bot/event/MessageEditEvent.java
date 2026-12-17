package talk.phreox.bot.event;

import tools.jackson.databind.JsonNode;

/**
 * Fired when an existing message is edited.
 */
public record MessageEditEvent(
        String spaceId,
        String channelId,
        String messageId,
        String senderId,
        String content,
        long editedAt,
        JsonNode raw
) implements BotEvent {
}
