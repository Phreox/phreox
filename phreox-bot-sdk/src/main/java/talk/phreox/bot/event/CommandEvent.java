package talk.phreox.bot.event;

import tools.jackson.databind.JsonNode;

import java.util.Map;

/**
 * Fired when a user invokes a registered native slash command on a space.
 */
public record CommandEvent(
        String interactionId,
        String spaceId,
        String channelId,
        String userId,
        String commandName,
        Map<String, String> options,
        JsonNode raw
) implements BotEvent {

    public CommandEvent {
        options = options == null ? Map.of() : Map.copyOf(options);
    }
}
