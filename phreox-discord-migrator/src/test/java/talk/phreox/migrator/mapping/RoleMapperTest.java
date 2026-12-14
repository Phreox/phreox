package talk.phreox.migrator.mapping;

import net.dv8tion.jda.api.Permission;
import org.junit.jupiter.api.Test;
import talk.phreox.migrator.discord.DiscordRole;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoleMapperTest {

    private final RoleMapper roleMapper = new RoleMapper(new PermissionMapper());

    @Test
    void ordersRolesByPositionDescendingWithStrictlyDecreasingPower() {
        var input = List.of(
                new DiscordRole("1", "@everyone", 0, true, "", false, false, Set.of(Permission.VIEW_CHANNEL)),
                new DiscordRole("2", "Member", 1, false, "#3498db", false, false, Set.of(Permission.MESSAGE_SEND)),
                new DiscordRole("3", "Admin", 10, false, "#e74c3c", true, true, Set.of(Permission.ADMINISTRATOR)),
                new DiscordRole("4", "Moderator", 5, false, "#2ecc71", true, false, Set.of(Permission.KICK_MEMBERS))
        );

        var result = roleMapper.map(input, new DeterministicIdGenerator());
        var roles = result.roles();

        assertEquals(4, roles.size());
        assertEquals("Admin", roles.get(0).name());
        assertEquals("Moderator", roles.get(1).name());
        assertEquals("Member", roles.get(2).name());
        assertEquals("@everyone", roles.get(3).name());

        assertEquals(100, roles.get(0).power());
        assertEquals(10, roles.get(3).power());

        for (int index = 0; index < roles.size() - 1; index++) {
            assertTrue(roles.get(index).power() > roles.get(index + 1).power(),
                    "Role powers must be strictly decreasing");
        }

        var admin = roles.get(0);
        assertTrue(admin.skipChannelPower());
        assertEquals("#e74c3c", admin.color());
        assertTrue(admin.hoist());
        assertTrue(admin.mentionable());
        assertEquals(admin.power(), admin.modifyPower());
        assertEquals(admin.power(), admin.talkPower());
        assertEquals(admin.power(), admin.joinPower());
        assertNull(admin.system());

        var moderator = roles.get(1);
        assertFalse(moderator.skipChannelPower());

        var everyone = roles.get(3);
        assertEquals("everyone", everyone.id());
        assertEquals("everyone", everyone.system());
        assertEquals("everyone", result.roleIdMap().get("1"));
    }
}
