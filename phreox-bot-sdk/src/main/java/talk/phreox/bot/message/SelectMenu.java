package talk.phreox.bot.message;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Interactive dropdown select menu component.
 */
public record SelectMenu(
        String customId,
        String placeholder,
        int minValues,
        int maxValues,
        boolean disabled,
        List<SelectOption> options
) implements Component {

    public SelectMenu {
        if (customId == null || customId.isBlank()) {
            throw new IllegalArgumentException("SelectMenu customId must not be blank");
        }
        if (options == null || options.isEmpty()) {
            throw new IllegalArgumentException("SelectMenu must contain at least one option");
        }
        if (minValues < 0 || maxValues < 1 || minValues > maxValues) {
            throw new IllegalArgumentException("Invalid SelectMenu selection bounds: min=" + minValues + ", max=" + maxValues);
        }
        options = List.copyOf(options);
    }

    public static Builder builder(String customId) {
        return new Builder(customId);
    }

    @Override
    public ObjectNode toJson(ObjectMapper mapper) {
        var node = mapper.createObjectNode();

        node.put("type", "select");
        node.put("customId", customId);

        if (placeholder != null && !placeholder.isBlank()) {
            node.put("placeholder", placeholder);
        }

        node.put("minValues", minValues);
        node.put("maxValues", maxValues);

        if (disabled) {
            node.put("disabled", true);
        }

        var array = node.putArray("options");
        for (var option : options) {
            array.add(option.toJson(mapper));
        }

        return node;
    }

    public static final class Builder {

        private final String customId;
        private String placeholder;
        private int minValues = 1;
        private int maxValues = 1;
        private boolean disabled;
        private final List<SelectOption> options = new ArrayList<>();

        private Builder(String customId) {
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

        public Builder option(SelectOption option) {
            this.options.add(option);
            return this;
        }

        public Builder option(String label, String value) {
            this.options.add(SelectOption.of(label, value));
            return this;
        }

        public Builder option(String label, String value, String description) {
            this.options.add(SelectOption.of(label, value, description));
            return this;
        }

        public SelectMenu build() {
            return new SelectMenu(customId, placeholder, minValues, maxValues, disabled, options);
        }
    }
}
