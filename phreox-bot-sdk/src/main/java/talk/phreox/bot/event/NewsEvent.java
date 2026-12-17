package talk.phreox.bot.event;

import tools.jackson.databind.JsonNode;

/**
 * Fired when Phreox news items are published, edited, or removed.
 */
public record NewsEvent(String newsId, String action, JsonNode raw) implements BotEvent {
}
