package talk.phreox.hqbot.store;

import java.time.Instant;

/**
 * Persisted moderation warning issued to a space member.
 */
public record WarningRecord(
        String id,
        String spaceId,
        String userId,
        String moderatorId,
        String reason,
        Instant createdAt
) {
}
