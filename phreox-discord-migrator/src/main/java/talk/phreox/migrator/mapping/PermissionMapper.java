package talk.phreox.migrator.mapping;

import net.dv8tion.jda.api.Permission;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Maps Discord JDA permissions to Phreox role permissions and channel overrides. */
public final class PermissionMapper {

    public static final String ALLOW = "allow";
    public static final String DENY = "deny";

    public record PermissionBinding(String phreoxId, Permission discordPermission) {
    }

    /** All 27 Phreox space permissions in canonical order. */
    public static final List<PermissionBinding> ROLE_PERMISSIONS = List.of(
            new PermissionBinding("viewChannels", Permission.VIEW_CHANNEL),
            new PermissionBinding("manageServer", Permission.MANAGE_SERVER),
            new PermissionBinding("manageRoles", Permission.MANAGE_ROLES),
            new PermissionBinding("manageChannels", Permission.MANAGE_CHANNEL),
            new PermissionBinding("manageEmojis", Permission.MANAGE_GUILD_EXPRESSIONS),
            new PermissionBinding("viewAuditLog", Permission.VIEW_AUDIT_LOGS),
            new PermissionBinding("createInvite", Permission.CREATE_INSTANT_INVITE),
            new PermissionBinding("kickMembers", Permission.KICK_MEMBERS),
            new PermissionBinding("banMembers", Permission.BAN_MEMBERS),
            new PermissionBinding("timeoutMembers", Permission.MODERATE_MEMBERS),
            new PermissionBinding("changeNickname", Permission.NICKNAME_CHANGE),
            new PermissionBinding("manageNicknames", Permission.NICKNAME_MANAGE),
            new PermissionBinding("sendMessages", Permission.MESSAGE_SEND),
            new PermissionBinding("embedLinks", Permission.MESSAGE_EMBED_LINKS),
            new PermissionBinding("attachFiles", Permission.MESSAGE_ATTACH_FILES),
            new PermissionBinding("addReactions", Permission.MESSAGE_ADD_REACTION),
            new PermissionBinding("useExternalEmojis", Permission.MESSAGE_EXT_EMOJI),
            new PermissionBinding("createPolls", Permission.MESSAGE_SEND_POLLS),
            new PermissionBinding("pinMessages", Permission.MESSAGE_MANAGE),
            new PermissionBinding("manageMessages", Permission.MESSAGE_MANAGE),
            new PermissionBinding("mentionEveryone", Permission.MESSAGE_MENTION_EVERYONE),
            new PermissionBinding("connect", Permission.VOICE_CONNECT),
            new PermissionBinding("speak", Permission.VOICE_SPEAK),
            new PermissionBinding("stream", Permission.VOICE_STREAM),
            new PermissionBinding("moveMembers", Permission.VOICE_MOVE_OTHERS),
            new PermissionBinding("muteMembers", Permission.VOICE_MUTE_OTHERS),
            new PermissionBinding("prioritySpeaker", Permission.PRIORITY_SPEAKER)
    );

    /** The 17 Phreox permissions that can be overridden on categories and channels. */
    public static final List<PermissionBinding> CHANNEL_PERMISSIONS = List.of(
            new PermissionBinding("viewChannels", Permission.VIEW_CHANNEL),
            new PermissionBinding("createInvite", Permission.CREATE_INSTANT_INVITE),
            new PermissionBinding("sendMessages", Permission.MESSAGE_SEND),
            new PermissionBinding("embedLinks", Permission.MESSAGE_EMBED_LINKS),
            new PermissionBinding("attachFiles", Permission.MESSAGE_ATTACH_FILES),
            new PermissionBinding("addReactions", Permission.MESSAGE_ADD_REACTION),
            new PermissionBinding("useExternalEmojis", Permission.MESSAGE_EXT_EMOJI),
            new PermissionBinding("createPolls", Permission.MESSAGE_SEND_POLLS),
            new PermissionBinding("pinMessages", Permission.MESSAGE_MANAGE),
            new PermissionBinding("manageMessages", Permission.MESSAGE_MANAGE),
            new PermissionBinding("mentionEveryone", Permission.MESSAGE_MENTION_EVERYONE),
            new PermissionBinding("connect", Permission.VOICE_CONNECT),
            new PermissionBinding("speak", Permission.VOICE_SPEAK),
            new PermissionBinding("stream", Permission.VOICE_STREAM),
            new PermissionBinding("moveMembers", Permission.VOICE_MOVE_OTHERS),
            new PermissionBinding("muteMembers", Permission.VOICE_MUTE_OTHERS),
            new PermissionBinding("prioritySpeaker", Permission.PRIORITY_SPEAKER)
    );

    public Map<String, String> mapRolePermissions(Set<Permission> discordPermissions, boolean everyone) {
        var granted = discordPermissions == null ? Set.<Permission>of() : discordPermissions;
        var administrator = granted.contains(Permission.ADMINISTRATOR);
        var mapped = new LinkedHashMap<String, String>();

        for (var binding : ROLE_PERMISSIONS) {
            var allowed = administrator || granted.contains(binding.discordPermission());

            if (allowed) {
                mapped.put(binding.phreoxId(), ALLOW);
                continue;
            }

            if (everyone) {
                mapped.put(binding.phreoxId(), DENY);
            }
        }

        return Collections.unmodifiableMap(mapped);
    }

    public Map<String, String> mapChannelOverride(Set<Permission> allowed, Set<Permission> denied) {
        var allowSet = allowed == null ? Set.<Permission>of() : allowed;
        var denySet = denied == null ? Set.<Permission>of() : denied;
        var mapped = new LinkedHashMap<String, String>();

        for (var binding : CHANNEL_PERMISSIONS) {
            if (allowSet.contains(binding.discordPermission())) {
                mapped.put(binding.phreoxId(), ALLOW);
                continue;
            }

            if (denySet.contains(binding.discordPermission())) {
                mapped.put(binding.phreoxId(), DENY);
            }
        }

        return Collections.unmodifiableMap(mapped);
    }
}
