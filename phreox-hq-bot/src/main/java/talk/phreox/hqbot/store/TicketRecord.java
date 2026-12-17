package talk.phreox.hqbot.store;

import java.time.Instant;

/**
 * Persisted support ticket linked to a private temporary channel.
 */
public record TicketRecord(
        String id,
        String spaceId,
        String channelId,
        String openerId,
        String status,
        Instant createdAt,
        Instant closedAt
) {

    public boolean isOpen() {
        return "OPEN".equalsIgnoreCase(status);
    }
}
