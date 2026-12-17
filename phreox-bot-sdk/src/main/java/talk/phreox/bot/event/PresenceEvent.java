package talk.phreox.bot.event;

import tools.jackson.databind.JsonNode;

/**
 * Fired when an account's presence status or activity changes.
 */
public record PresenceEvent(String accountId, String status, JsonNode raw) implements BotEvent {
}
