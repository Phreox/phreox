package talk.phreox.migrator.discord;

import net.dv8tion.jda.api.Permission;

import java.util.Set;

/** Immutable read-only snapshot of a role permission override on a Discord category or channel. */
public record DiscordRoleOverride(
        String roleId,
        Set<Permission> allowed,
        Set<Permission> denied
) {
}
