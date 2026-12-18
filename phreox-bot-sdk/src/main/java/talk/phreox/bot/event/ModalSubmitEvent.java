package talk.phreox.bot.event;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;

/**
 * Fired when a user submits a bot-opened {@link talk.phreox.bot.message.Modal} dialog.
 */
public record ModalSubmitEvent(
        String modalSessionId,
        String interactionId,
        String spaceId,
        String channelId,
        String userId,
        String customId,
        JsonNode values,
        JsonNode resolved,
        JsonNode raw
) implements BotEvent {

    public Optional<String> text(String fieldId) {
        if (values == null || fieldId == null) {
            return Optional.empty();
        }
        var node = values.path(fieldId);
        if (node.isMissingNode() || node.isNull()) {
            return Optional.empty();
        }
        return Optional.of(node.asString(""));
    }

    public String text(String fieldId, String defaultValue) {
        return text(fieldId).filter(s -> !s.isBlank()).orElse(defaultValue);
    }

    public OptionalDouble number(String fieldId) {
        if (values == null || fieldId == null) {
            return OptionalDouble.empty();
        }
        var node = values.path(fieldId);
        if (node.isNumber()) {
            return OptionalDouble.of(node.asDouble());
        }
        if (node.isString()) {
            try {
                return OptionalDouble.of(Double.parseDouble(node.asString("").trim()));
            } catch (NumberFormatException ignored) {
                return OptionalDouble.empty();
            }
        }
        return OptionalDouble.empty();
    }

    public OptionalLong integer(String fieldId) {
        var num = number(fieldId);
        return num.isPresent() ? OptionalLong.of(Math.round(num.getAsDouble())) : OptionalLong.empty();
    }

    public boolean bool(String fieldId) {
        if (values == null || fieldId == null) {
            return false;
        }
        return values.path(fieldId).asBoolean(false);
    }

    public List<String> values(String fieldId) {
        if (values == null || fieldId == null) {
            return List.of();
        }
        var node = values.path(fieldId);
        if (node.isArray()) {
            var out = new ArrayList<String>();
            node.forEach(item -> {
                var text = item.asString("").strip();
                if (!text.isEmpty()) {
                    out.add(text);
                }
            });
            return List.copyOf(out);
        }
        if (node.isString() && !node.asString("").isBlank()) {
            return List.of(node.asString("").strip());
        }
        return List.of();
    }

    public Optional<String> firstValue(String fieldId) {
        var list = values(fieldId);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    public List<String> roleIds(String fieldId) {
        return values(fieldId).stream()
                .map(v -> v.startsWith("role:") ? v.substring(5) : v)
                .toList();
    }

    public List<String> userIds(String fieldId) {
        return values(fieldId).stream()
                .map(v -> v.startsWith("user:") ? v.substring(5) : v)
                .toList();
    }

    public List<String> channelIds(String fieldId) {
        return values(fieldId);
    }

    public Map<String, JsonNode> resolvedRoles() {
        return readResolvedBucket("roles");
    }

    public Map<String, JsonNode> resolvedChannels() {
        return readResolvedBucket("channels");
    }

    public Map<String, JsonNode> resolvedUsers() {
        return readResolvedBucket("users");
    }

    private Map<String, JsonNode> readResolvedBucket(String bucket) {
        var out = new LinkedHashMap<String, JsonNode>();
        if (resolved == null || !resolved.path(bucket).isObject()) {
            return Map.of();
        }
        resolved.path(bucket).properties().forEach(entry -> out.put(entry.getKey(), entry.getValue()));
        return Map.copyOf(out);
    }
}
