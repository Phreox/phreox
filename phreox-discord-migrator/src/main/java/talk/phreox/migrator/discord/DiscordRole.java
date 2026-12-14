package talk.phreox.migrator.discord;

import net.dv8tion.jda.api.Permission;

import java.util.Set;

/** Immutable read-only snapshot of a Discord role. */
public record DiscordRole(
        String id,
        String name,
        int position,
        boolean everyone,
        String colorHex,
        boolean hoist,
        boolean mentionable,
        Set<Permission> permissions
) {
}
