package talk.phreox.migrator.mapping;

import net.dv8tion.jda.api.Permission;
import talk.phreox.migrator.discord.DiscordRole;
import talk.phreox.migrator.model.PhreoxRole;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Maps Discord roles into ordered Phreox roles with strictly decreasing powers. */
public final class RoleMapper {

    public static final String EVERYONE_ROLE_ID = "everyone";
    public static final int MAX_ROLE_POWER = 100;
    public static final int DEFAULT_EVERYONE_POWER = 10;

    private static final int MIN_ELEVATED_POWER = 11;
    private static final int MAX_STRICT_STANDARD_ROLES = MAX_ROLE_POWER - MIN_ELEVATED_POWER + 1;

    private final PermissionMapper permissionMapper;

    public RoleMapper(PermissionMapper permissionMapper) {
        this.permissionMapper = permissionMapper;
    }

    public record RoleMappingResult(List<PhreoxRole> roles, Map<String, String> roleIdMap) {
    }

    public RoleMappingResult map(List<DiscordRole> discordRoles, DeterministicIdGenerator idGenerator) {
        var elevated = new ArrayList<DiscordRole>();
        DiscordRole everyoneRole = null;

        for (var role : discordRoles) {
            if (role.everyone()) {
                everyoneRole = role;
                continue;
            }

            elevated.add(role);
        }

        elevated.sort(Comparator.comparingInt(DiscordRole::position).reversed().thenComparing(DiscordRole::id));

        var roles = new ArrayList<PhreoxRole>(elevated.size() + 1);
        var roleIdMap = new LinkedHashMap<String, String>();
        var totalElevated = elevated.size();
        var everyonePower = totalElevated <= MAX_STRICT_STANDARD_ROLES ? DEFAULT_EVERYONE_POWER : 0;

        for (int index = 0; index < totalElevated; index++) {
            var discordRole = elevated.get(index);
            var phreoxId = idGenerator.generate("role", discordRole.id());
            var power = computePower(index, totalElevated, everyonePower);

            roleIdMap.put(discordRole.id(), phreoxId);
            roles.add(toPhreoxRole(phreoxId, discordRole, power, null));
        }

        if (everyoneRole != null) {
            roleIdMap.put(everyoneRole.id(), EVERYONE_ROLE_ID);
            roles.add(toPhreoxRole(EVERYONE_ROLE_ID, everyoneRole, everyonePower, "everyone"));
        }

        return new RoleMappingResult(List.copyOf(roles), Map.copyOf(roleIdMap));
    }

    private PhreoxRole toPhreoxRole(String phreoxId, DiscordRole role, int power, String system) {
        var administrator = role.permissions() != null && role.permissions().contains(Permission.ADMINISTRATOR);
        var perms = permissionMapper.mapRolePermissions(role.permissions(), role.everyone());
        var color = role.colorHex() == null ? "" : role.colorHex();

        return new PhreoxRole(
                phreoxId,
                role.name(),
                color,
                power,
                power,
                power,
                power,
                administrator,
                role.hoist(),
                role.mentionable(),
                false,
                perms,
                system
        );
    }

    private int computePower(int index, int totalElevated, int everyonePower) {
        if (totalElevated <= 1) {
            return MAX_ROLE_POWER;
        }

        var minPower = everyonePower + 1;
        var span = MAX_ROLE_POWER - minPower;

        if (totalElevated <= span + 1) {
            return (int) Math.round(MAX_ROLE_POWER - (index * ((double) span / (totalElevated - 1))));
        }

        var scaled = (int) Math.round(MAX_ROLE_POWER - (index * ((double) span / (totalElevated - 1))));
        return Math.max(minPower, Math.min(MAX_ROLE_POWER, scaled));
    }
}
