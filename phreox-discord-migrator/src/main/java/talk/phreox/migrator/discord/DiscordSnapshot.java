package talk.phreox.migrator.discord;

import java.util.List;

/** Immutable read-only snapshot of a Discord guild's structure and roles. */
public record DiscordSnapshot(
        String id,
        String name,
        String description,
        String iconUrl,
        List<DiscordRole> roles,
        List<DiscordCategory> categories,
        List<DiscordChannel> topLevelChannels
) {
}
