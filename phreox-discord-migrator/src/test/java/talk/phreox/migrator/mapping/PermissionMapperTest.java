package talk.phreox.migrator.mapping;

import net.dv8tion.jda.api.Permission;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PermissionMapperTest {

    private final PermissionMapper mapper = new PermissionMapper();

    @Test
    void mapsAdministratorToAllTwentySevenAllowedPermissions() {
        var perms = mapper.mapRolePermissions(Set.of(Permission.ADMINISTRATOR), false);

        assertEquals(27, perms.size());
        assertTrue(perms.values().stream().allMatch(PermissionMapper.ALLOW::equals));
    }

    @Test
    void mapsEveryoneExplicitlyWithAllowAndDenyAcrossAllPermissions() {
        var granted = Set.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.VOICE_CONNECT);
        var perms = mapper.mapRolePermissions(granted, true);

        assertEquals(27, perms.size());
        assertEquals(PermissionMapper.ALLOW, perms.get("viewChannels"));
        assertEquals(PermissionMapper.ALLOW, perms.get("sendMessages"));
        assertEquals(PermissionMapper.ALLOW, perms.get("connect"));
        assertEquals(PermissionMapper.DENY, perms.get("manageServer"));
        assertEquals(PermissionMapper.DENY, perms.get("speak"));
        assertEquals(PermissionMapper.DENY, perms.get("attachFiles"));
    }

    @Test
    void mapsNonEveryoneRoleAdditivelyOmittingUnsetPermissions() {
        var granted = Set.of(
                Permission.KICK_MEMBERS,
                Permission.MESSAGE_MANAGE,
                Permission.MODERATE_MEMBERS,
                Permission.VOICE_MUTE_OTHERS
        );
        var perms = mapper.mapRolePermissions(granted, false);

        assertEquals(PermissionMapper.ALLOW, perms.get("kickMembers"));
        assertEquals(PermissionMapper.ALLOW, perms.get("pinMessages"));
        assertEquals(PermissionMapper.ALLOW, perms.get("manageMessages"));
        assertEquals(PermissionMapper.ALLOW, perms.get("timeoutMembers"));
        assertEquals(PermissionMapper.ALLOW, perms.get("muteMembers"));
        assertNull(perms.get("banMembers"));
        assertNull(perms.get("viewChannels"));
    }

    @Test
    void mapsOnlySeventeenChannelOverridablePermissions() {
        var allowed = Set.of(
                Permission.VIEW_CHANNEL,
                Permission.MESSAGE_SEND,
                Permission.VOICE_STREAM,
                Permission.MANAGE_SERVER,
                Permission.BAN_MEMBERS
        );
        var denied = Set.of(
                Permission.MESSAGE_ADD_REACTION,
                Permission.VOICE_SPEAK,
                Permission.KICK_MEMBERS
        );

        var override = mapper.mapChannelOverride(allowed, denied);

        assertEquals(PermissionMapper.ALLOW, override.get("viewChannels"));
        assertEquals(PermissionMapper.ALLOW, override.get("sendMessages"));
        assertEquals(PermissionMapper.ALLOW, override.get("stream"));
        assertEquals(PermissionMapper.DENY, override.get("addReactions"));
        assertEquals(PermissionMapper.DENY, override.get("speak"));
        assertFalse(override.containsKey("manageServer"));
        assertFalse(override.containsKey("banMembers"));
        assertFalse(override.containsKey("kickMembers"));
        assertEquals(17, PermissionMapper.CHANNEL_PERMISSIONS.size());
    }
}
