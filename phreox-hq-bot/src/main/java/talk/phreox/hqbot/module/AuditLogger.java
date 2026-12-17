package talk.phreox.hqbot.module;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import talk.phreox.bot.automation.SpaceCache;
import talk.phreox.bot.client.PhreoxRestClient;
import talk.phreox.bot.message.Embed;
import talk.phreox.bot.message.MessageCreate;
import talk.phreox.hqbot.IgnisConfig;

import java.util.List;

/**
 * Shared helper for staff permission checks and color-coded {@code #audit-log} embed publishing.
 */
public final class AuditLogger {

    private static final Logger LOGGER = LoggerFactory.getLogger(AuditLogger.class);

    private final IgnisConfig config;
    private final PhreoxRestClient rest;
    private final SpaceCache cache;

    public AuditLogger(IgnisConfig config, PhreoxRestClient rest, SpaceCache cache) {
        this.config = config;
        this.rest = rest;
        this.cache = cache;
    }

    public void log(String spaceId, Embed embed) {
        var logChannel = config.logChannelId();
        var targetSpace = spaceId == null || spaceId.isBlank() ? config.hqSpaceId() : spaceId;
        if (logChannel.isEmpty() || targetSpace.isEmpty()) {
            return;
        }

        try {
            rest.sendMessage(targetSpace, logChannel, MessageCreate.of(embed));
        } catch (RuntimeException exception) {
            LOGGER.warn("Failed to post audit log embed in {}/{}: {}", targetSpace, logChannel, exception.getMessage());
        }
    }

    public boolean isStaff(String spaceId, String userId) {
        if (spaceId == null || spaceId.isBlank() || userId == null || userId.isBlank()) {
            return false;
        }

        try {
            var snapshot = cache.space(spaceId);
            if (snapshot.ownerId().equals(userId)) {
                return true;
            }

            var userRoleIds = snapshot.memberRoles().getOrDefault(userId, List.of());
            for (var roleId : userRoleIds) {
                if (config.staffRoles().contains(roleId)) {
                    return true;
                }
            }

            for (var role : snapshot.roles()) {
                if (!userRoleIds.contains(role.id())) {
                    continue;
                }
                if (config.staffRoles().contains(role.name())
                        || role.permissions().contains("administrator")
                        || role.permissions().contains("manageServer")
                        || role.permissions().contains("timeoutMembers")
                        || role.permissions().contains("banMembers")
                        || role.permissions().contains("kickMembers")) {
                    return true;
                }
            }
        } catch (RuntimeException exception) {
            LOGGER.debug("Staff check fallback for user {} in space {}: {}", userId, spaceId, exception.getMessage());
        }

        return false;
    }
}
