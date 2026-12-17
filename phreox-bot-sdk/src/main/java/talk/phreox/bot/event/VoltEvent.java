package talk.phreox.bot.event;

import tools.jackson.databind.JsonNode;

/**
 * Fired when Volt allocations or space Volt levels change.
 */
public record VoltEvent(String spaceId, JsonNode raw) implements BotEvent {
}
