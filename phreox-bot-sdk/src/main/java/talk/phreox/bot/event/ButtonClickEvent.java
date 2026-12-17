package talk.phreox.bot.event;

import tools.jackson.databind.JsonNode;

/**
 * Fired when a user clicks an interactive {@link talk.phreox.bot.message.Button}.
 */
public record ButtonClickEvent(
        String interactionId,
        String spaceId,
        String channelId,
        String messageId,
        String userId,
        String customId,
        JsonNode raw
) implements BotEvent {
}
