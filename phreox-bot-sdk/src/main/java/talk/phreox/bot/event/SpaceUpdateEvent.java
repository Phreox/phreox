package talk.phreox.bot.event;

import tools.jackson.databind.JsonNode;

/**
 * Fired when a space's state, layout, roles, or membership changes.
 */
public record SpaceUpdateEvent(String spaceId, boolean removed, JsonNode raw) implements BotEvent {
}
