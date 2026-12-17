package talk.phreox.bot.message;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Single selectable entry inside a {@link SelectMenu}.
 */
public record SelectOption(
        String label,
        String value,
        String description,
        String emoji,
        boolean defaultSelected
) {

    public SelectOption {
        if (label == null || label.isBlank()) {
            throw new IllegalArgumentException("SelectOption label must not be blank");
        }
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("SelectOption value must not be blank");
        }
    }

    public static SelectOption of(String label, String value) {
        return new SelectOption(label, value, null, null, false);
    }

    public static SelectOption of(String label, String value, String description) {
        return new SelectOption(label, value, description, null, false);
    }

    public SelectOption withEmoji(String emoji) {
        return new SelectOption(label, value, description, emoji, defaultSelected);
    }

    public SelectOption withDefault(boolean defaultSelected) {
        return new SelectOption(label, value, description, emoji, defaultSelected);
    }

    public ObjectNode toJson(ObjectMapper mapper) {
        var node = mapper.createObjectNode();

        node.put("label", label);
        node.put("value", value);

        if (description != null && !description.isBlank()) {
            node.put("description", description);
        }
        if (emoji != null && !emoji.isBlank()) {
            node.put("emoji", emoji);
        }
        if (defaultSelected) {
            node.put("default", true);
        }

        return node;
    }
}
