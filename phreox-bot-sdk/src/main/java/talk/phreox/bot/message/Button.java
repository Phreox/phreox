package talk.phreox.bot.message;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Interactive button component for Phreox messages.
 */
public record Button(
        Style style,
        String customId,
        String label,
        String emoji,
        String url,
        boolean disabled
) implements Component {

    public enum Style {
        PRIMARY("primary"),
        SECONDARY("secondary"),
        SUCCESS("success"),
        DANGER("danger"),
        LINK("link");

        private final String wireValue;

        Style(String wireValue) {
            this.wireValue = wireValue;
        }

        public String wireValue() {
            return wireValue;
        }
    }

    public Button {
        if (style == null) {
            throw new IllegalArgumentException("Button style is required");
        }
        if ((label == null || label.isBlank()) && (emoji == null || emoji.isBlank())) {
            throw new IllegalArgumentException("Button requires a label or an emoji");
        }
        if (style == Style.LINK && (url == null || url.isBlank())) {
            throw new IllegalArgumentException("LINK button requires a URL");
        }
        if (style != Style.LINK && (customId == null || customId.isBlank())) {
            throw new IllegalArgumentException("Non-LINK button requires a customId");
        }
    }

    public static Button primary(String customId, String label) {
        return new Button(Style.PRIMARY, customId, label, null, null, false);
    }

    public static Button secondary(String customId, String label) {
        return new Button(Style.SECONDARY, customId, label, null, null, false);
    }

    public static Button success(String customId, String label) {
        return new Button(Style.SUCCESS, customId, label, null, null, false);
    }

    public static Button danger(String customId, String label) {
        return new Button(Style.DANGER, customId, label, null, null, false);
    }

    public static Button link(String url, String label) {
        return new Button(Style.LINK, null, label, null, url, false);
    }

    public Button withEmoji(String emoji) {
        return new Button(style, customId, label, emoji, url, disabled);
    }

    public Button withDisabled(boolean disabled) {
        return new Button(style, customId, label, emoji, url, disabled);
    }

    @Override
    public ObjectNode toJson(ObjectMapper mapper) {
        var node = mapper.createObjectNode();

        node.put("type", "button");
        node.put("style", style.wireValue());

        if (customId != null && !customId.isBlank()) {
            node.put("customId", customId);
        }
        if (label != null && !label.isBlank()) {
            node.put("label", label);
        }
        if (emoji != null && !emoji.isBlank()) {
            node.put("emoji", emoji);
        }
        if (url != null && !url.isBlank()) {
            node.put("url", url);
        }
        if (disabled) {
            node.put("disabled", true);
        }

        return node;
    }
}
