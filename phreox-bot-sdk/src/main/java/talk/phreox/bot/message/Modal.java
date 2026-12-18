package talk.phreox.bot.message;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Interactive multi-field bot modal dialog opened for a targeted user.
 */
public record Modal(
        String customId,
        String title,
        String description,
        String icon,
        String accentColor,
        String submitLabel,
        String cancelLabel,
        Size size,
        List<ModalField> fields
) {

    public static final int MAX_FIELDS = 25;

    public enum Size {

        SM("sm"),
        MD("md"),
        LG("lg");

        private final String wire;

        Size(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }
    }

    public Modal {
        if (customId == null || customId.isBlank()) {
            throw new IllegalArgumentException("Modal customId must not be blank");
        }
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Modal title must not be blank");
        }
        if (fields == null || fields.isEmpty() || fields.size() > MAX_FIELDS) {
            throw new IllegalArgumentException("Modal must have 1 to " + MAX_FIELDS + " fields");
        }
        size = size == null ? Size.MD : size;
        fields = List.copyOf(fields);
    }

    public static Builder builder(String customId, String title) {
        return new Builder(customId, title);
    }

    public ObjectNode toJson(ObjectMapper mapper) {
        var node = mapper.createObjectNode();

        node.put("customId", customId);
        node.put("title", title);

        if (description != null && !description.isBlank()) {
            node.put("description", description);
        }
        if (icon != null && !icon.isBlank()) {
            node.put("icon", icon);
        }
        if (accentColor != null && !accentColor.isBlank()) {
            node.put("accentColor", accentColor);
        }
        if (submitLabel != null && !submitLabel.isBlank()) {
            node.put("submitLabel", submitLabel);
        }
        if (cancelLabel != null && !cancelLabel.isBlank()) {
            node.put("cancelLabel", cancelLabel);
        }
        node.put("size", size.wire());

        var arr = node.putArray("fields");
        for (var field : fields) {
            arr.add(field.toJson(mapper));
        }

        return node;
    }

    public static final class Builder {

        private final String customId;
        private final String title;
        private String description;
        private String icon;
        private String accentColor;
        private String submitLabel;
        private String cancelLabel;
        private Size size = Size.MD;
        private final List<ModalField> fields = new ArrayList<>();

        private Builder(String customId, String title) {
            this.customId = customId;
            this.title = title;
        }

        public Builder description(String description) {
            this.description = description;
            return this;
        }

        public Builder icon(String icon) {
            this.icon = icon;
            return this;
        }

        public Builder accentColor(String accentColor) {
            this.accentColor = accentColor;
            return this;
        }

        public Builder submitLabel(String submitLabel) {
            this.submitLabel = submitLabel;
            return this;
        }

        public Builder cancelLabel(String cancelLabel) {
            this.cancelLabel = cancelLabel;
            return this;
        }

        public Builder size(Size size) {
            this.size = size;
            return this;
        }

        public Builder field(ModalField field) {
            if (field != null) {
                this.fields.add(field);
            }
            return this;
        }

        public Builder field(ModalField.Builder builder) {
            if (builder != null) {
                this.fields.add(builder.build());
            }
            return this;
        }

        public Builder divider(String label) {
            return field(ModalField.divider(label));
        }

        public Modal build() {
            return new Modal(customId, title, description, icon, accentColor, submitLabel, cancelLabel, size, fields);
        }
    }
}
