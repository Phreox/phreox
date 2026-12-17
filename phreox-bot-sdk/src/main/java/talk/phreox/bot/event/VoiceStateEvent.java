package talk.phreox.bot.event;

import tools.jackson.databind.JsonNode;

/**
 * Fired when voice channel occupancy or mute/deafen state changes in a space.
 */
public record VoiceStateEvent(String spaceId, String channelId, String userId, JsonNode raw) implements BotEvent {
}
