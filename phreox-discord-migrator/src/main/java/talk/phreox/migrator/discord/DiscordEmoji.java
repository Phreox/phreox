package talk.phreox.migrator.discord;

/** Immutable read-only snapshot of a Discord custom guild emoji. */
public record DiscordEmoji(
        String id,
        String name,
        String imageUrl,
        boolean animated
) {
}
