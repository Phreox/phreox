package talk.phreox.migrator.discord;

import java.util.List;

/** Immutable read-only snapshot of a Discord guild's structure, roles, and custom emojis. */
public record DiscordSnapshot(
        String id,
        String name,
        String description,
        String iconUrl,
        List<DiscordRole> roles,
        List<DiscordCategory> categories,
        List<DiscordChannel> topLevelChannels,
        List<DiscordEmoji> emojis
) {

    public DiscordSnapshot {
        emojis = emojis == null ? List.of() : List.copyOf(emojis);
    }

    public DiscordSnapshot(
            String id,
            String name,
            String description,
            String iconUrl,
            List<DiscordRole> roles,
            List<DiscordCategory> categories,
            List<DiscordChannel> topLevelChannels) {
        this(id, name, description, iconUrl, roles, categories, topLevelChannels, List.of());
    }
}
