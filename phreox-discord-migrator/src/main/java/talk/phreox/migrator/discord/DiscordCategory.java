package talk.phreox.migrator.discord;

import java.util.List;

/** Immutable read-only snapshot of a Discord category and its child channels. */
public record DiscordCategory(
        String id,
        String name,
        int position,
        List<DiscordChannel> channels,
        List<DiscordRoleOverride> roleOverrides
) {
}
