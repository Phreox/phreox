package talk.phreox.bot.event;

import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fired when a user picks one or more options from a {@link talk.phreox.bot.message.SelectMenu}
 * or {@link talk.phreox.bot.message.EntitySelectMenu} (role, user, channel, or mentionable select).
 */
public record SelectMenuEvent(
        String interactionId,
        String spaceId,
        String channelId,
        String messageId,
        String userId,
        String customId,
        List<String> values,
        JsonNode raw
) implements BotEvent {

    public SelectMenuEvent {
        values = values == null ? List.of() : List.copyOf(values);
    }

    public String componentType() {
        return raw == null ? "select" : raw.path("componentType").asString("select");
    }

    public boolean isRoleSelect() {
        return "role_select".equalsIgnoreCase(componentType());
    }

    public boolean isUserSelect() {
        return "user_select".equalsIgnoreCase(componentType());
    }

    public boolean isChannelSelect() {
        return "channel_select".equalsIgnoreCase(componentType());
    }

    public boolean isMentionableSelect() {
        return "mentionable_select".equalsIgnoreCase(componentType());
    }

    public List<String> roleIds() {
        return values.stream()
                .filter(v -> !v.startsWith("user:"))
                .map(v -> v.startsWith("role:") ? v.substring(5) : v)
                .toList();
    }

    public List<String> userIds() {
        return values.stream()
                .filter(v -> !v.startsWith("role:"))
                .map(v -> v.startsWith("user:") ? v.substring(5) : v)
                .toList();
    }

    public Map<String, JsonNode> resolvedRoles() {
        return resolvedBucket("roles");
    }

    public Map<String, JsonNode> resolvedChannels() {
        return resolvedBucket("channels");
    }

    public Map<String, JsonNode> resolvedUsers() {
        return resolvedBucket("users");
    }

    private Map<String, JsonNode> resolvedBucket(String bucket) {
        if (raw == null || !raw.path("resolved").path(bucket).isObject()) {
            return Map.of();
        }
        var out = new LinkedHashMap<String, JsonNode>();
        raw.path("resolved").path(bucket).properties().forEach(entry -> out.put(entry.getKey(), entry.getValue()));
        return Map.copyOf(out);
    }
}
