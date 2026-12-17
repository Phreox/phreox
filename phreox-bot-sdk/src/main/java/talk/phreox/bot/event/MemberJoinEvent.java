package talk.phreox.bot.event;

import java.time.Instant;

/**
 * Fired when an account joins a space.
 */
public record MemberJoinEvent(String spaceId, String userId, Instant joinedAt) implements BotEvent {
}
