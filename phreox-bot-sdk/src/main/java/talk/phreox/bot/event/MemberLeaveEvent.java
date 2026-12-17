package talk.phreox.bot.event;

import java.time.Instant;

/**
 * Fired when an account leaves or is removed from a space.
 */
public record MemberLeaveEvent(String spaceId, String userId, Instant leftAt) implements BotEvent {
}
