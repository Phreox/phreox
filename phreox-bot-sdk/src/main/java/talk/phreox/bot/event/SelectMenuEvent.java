package talk.phreox.bot.event;

import tools.jackson.databind.JsonNode;

import java.util.List;

/**
 * Fired when a user picks one or more options from a {@link talk.phreox.bot.message.SelectMenu}.
 */
public record SelectMenuEvent(
        String interactionId,
        String spaceId,
        String channelId,
        String messageId,
        String userId,
        String customId,
        List<String> values,
        JsonNode raw
) implements BotEvent {

    public SelectMenuEvent {
        values = values == null ? List.of() : List.copyOf(values);
    }
}
