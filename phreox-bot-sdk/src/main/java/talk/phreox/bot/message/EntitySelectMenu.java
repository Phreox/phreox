package talk.phreox.bot.message;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Interactive entity select menu component for choosing Space users, roles, channels (filtered by {@link ChannelType}),
 * or mentionables (users + roles) directly inside a chat message.
 */
public record EntitySelectMenu(
        Kind kind,
        String customId,
        String placeholder,
        int minValues,
        int maxValues,
        boolean disabled,
        List<ChannelType> channelTypes,
        List<String> defaultValues,
        Boolean excludeEveryone
) implements Component {

    public enum Kind {

        USER("user_select"),
        ROLE("role_select"),
        CHANNEL("channel_select"),
        MENTIONABLE("mentionable_select");

        private final String wire;

        Kind(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }
    }

    public EntitySelectMenu {
        if (kind == null) {
            throw new IllegalArgumentException("EntitySelectMenu kind must not be null");
        }
        if (customId == null || customId.isBlank()) {
            throw new IllegalArgumentException("EntitySelectMenu customId must not be blank");
        }
        if (minValues < 0 || maxValues < 1 || minValues > maxValues) {
            throw new IllegalArgumentException("Invalid EntitySelectMenu selection bounds: min=" + minValues + ", max=" + maxValues);
        }
        channelTypes = channelTypes == null ? List.of() : List.copyOf(channelTypes);
        defaultValues = defaultValues == null ? List.of() : List.copyOf(defaultValues);
    }

    public static Builder user(String customId) {
        return new Builder(Kind.USER, customId);
    }

    public static Builder role(String customId) {
        return new Builder(Kind.ROLE, customId);
    }

    public static Builder channel(String customId) {
        return new Builder(Kind.CHANNEL, customId);
    }

    public static Builder mentionable(String customId) {
        return new Builder(Kind.MENTIONABLE, customId);
    }

    @Override
    public ObjectNode toJson(ObjectMapper mapper) {
        var node = mapper.createObjectNode();

        node.put("type", kind.wire());
        node.put("customId", customId);

        if (placeholder != null && !placeholder.isBlank()) {
            node.put("placeholder", placeholder);
        }

        node.put("minValues", minValues);
        node.put("maxValues", maxValues);

        if (disabled) {
            node.put("disabled", true);
        }

        if (!channelTypes.isEmpty()) {
            var arr = node.putArray("channelTypes");
            for (var type : channelTypes) {
                arr.add(type.wire());
            }
        }

        if (!defaultValues.isEmpty()) {
            var arr = node.putArray("defaultValues");
            for (var id : defaultValues) {
                arr.add(id);
            }
        }

        if (excludeEveryone != null) {
            node.put("excludeEveryone", excludeEveryone);
        }

        return node;
    }

    public static final class Builder {

        private final Kind kind;
        private final String customId;
        private String placeholder;
        private int minValues = 1;
        private int maxValues = 1;
        private boolean disabled;
        private final List<ChannelType> channelTypes = new ArrayList<>();
        private final List<String> defaultValues = new ArrayList<>();
        private Boolean excludeEveryone;

        private Builder(Kind kind, String customId) {
            this.kind = kind;
            this.customId = customId;
        }

        public Builder placeholder(String placeholder) {
            this.placeholder = placeholder;
            return this;
        }

        public Builder minValues(int minValues) {
            this.minValues = minValues;
            return this;
        }

        public Builder maxValues(int maxValues) {
            this.maxValues = maxValues;
            return this;
        }

        public Builder disabled(boolean disabled) {
            this.disabled = disabled;
            return this;
        }

        public Builder channelTypes(ChannelType... types) {
            if (types != null) {
                this.channelTypes.addAll(Arrays.asList(types));
            }
            return this;
        }

        public Builder defaultValues(String... ids) {
            if (ids != null) {
                this.defaultValues.addAll(Arrays.asList(ids));
            }
            return this;
        }

        public Builder excludeEveryone(boolean excludeEveryone) {
            this.excludeEveryone = excludeEveryone;
            return this;
        }

        public EntitySelectMenu build() {
            return new EntitySelectMenu(kind, customId, placeholder, minValues, maxValues, disabled, channelTypes, defaultValues, excludeEveryone);
        }
    }
}
