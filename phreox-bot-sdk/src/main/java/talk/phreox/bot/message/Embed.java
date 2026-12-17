package talk.phreox.bot.message;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Immutable rich embed attached to a Phreox message.
 */
public record Embed(
        String title,
        String description,
        String url,
        Integer color,
        Author author,
        String thumbnail,
        String image,
        List<Field> fields,
        Footer footer,
        Instant timestamp
) {

    public static final int COLOR_EMBER = 0xFF5A1F;
    public static final int COLOR_SUCCESS = 0x22C55E;
    public static final int COLOR_WARNING = 0xF59E0B;
    public static final int COLOR_DANGER = 0xEF4444;
    public static final int COLOR_INFO = 0x3B82F6;

    private static final ObjectMapper DEFAULT_MAPPER = new ObjectMapper();

    public record Author(String name, String url, String iconUrl) {

        public Author {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Embed author name must not be blank");
            }
        }
    }

    public record Footer(String text, String iconUrl) {

        public Footer {
            if (text == null || text.isBlank()) {
                throw new IllegalArgumentException("Embed footer text must not be blank");
            }
        }
    }

    public record Field(String name, String value, boolean inline) {

        public Field {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Embed field name must not be blank");
            }
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("Embed field value must not be blank");
            }
        }
    }

    public Embed {
        fields = fields == null ? List.of() : List.copyOf(fields);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static int parseHexColor(String hex) {
        if (hex == null || hex.isBlank()) {
            throw new IllegalArgumentException("Color string must not be blank");
        }

        var normalized = hex.strip();
        if (normalized.startsWith("#")) {
            normalized = normalized.substring(1);
        }
        if (normalized.startsWith("0x") || normalized.startsWith("0X")) {
            normalized = normalized.substring(2);
        }
        if (normalized.length() != 6) {
            throw new IllegalArgumentException("Hex color must be 6 hex digits: " + hex);
        }

        return Integer.parseInt(normalized, 16);
    }

    public ObjectNode toJson() {
        return toJson(DEFAULT_MAPPER);
    }

    public ObjectNode toJson(ObjectMapper mapper) {
        var node = mapper.createObjectNode();

        putIfPresent(node, "title", title);
        putIfPresent(node, "description", description);
        putIfPresent(node, "url", url);

        if (color != null) {
            node.put("color", color);
        }

        if (author != null) {
            var authorNode = node.putObject("author");
            authorNode.put("name", author.name());
            putIfPresent(authorNode, "url", author.url());
            putIfPresent(authorNode, "iconUrl", author.iconUrl());
        }

        if (thumbnail != null && !thumbnail.isBlank()) {
            node.putObject("thumbnail").put("url", thumbnail);
        }

        if (image != null && !image.isBlank()) {
            node.putObject("image").put("url", image);
        }

        if (!fields.isEmpty()) {
            var array = node.putArray("fields");
            for (var field : fields) {
                var item = array.addObject();
                item.put("name", field.name());
                item.put("value", field.value());
                item.put("inline", field.inline());
            }
        }

        if (footer != null) {
            var footerNode = node.putObject("footer");
            footerNode.put("text", footer.text());
            putIfPresent(footerNode, "iconUrl", footer.iconUrl());
        }

        if (timestamp != null) {
            node.put("timestamp", timestamp.toString());
        }

        return node;
    }

    private static void putIfPresent(ObjectNode node, String key, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        node.put(key, value);
    }

    public static final class Builder {

        private String title;
        private String description;
        private String url;
        private Integer color;
        private Author author;
        private String thumbnail;
        private String image;
        private final List<Field> fields = new ArrayList<>();
        private Footer footer;
        private Instant timestamp;

        public Builder title(String title) {
            this.title = title;
            return this;
        }

        public Builder description(String description) {
            this.description = description;
            return this;
        }

        public Builder url(String url) {
            this.url = url;
            return this;
        }

        public Builder color(int color) {
            this.color = color & 0xFFFFFF;
            return this;
        }

        public Builder color(String hexColor) {
            this.color = parseHexColor(hexColor);
            return this;
        }

        public Builder author(String name) {
            this.author = new Author(name, null, null);
            return this;
        }

        public Builder author(String name, String url, String iconUrl) {
            this.author = new Author(name, url, iconUrl);
            return this;
        }

        public Builder thumbnail(String thumbnailUrl) {
            this.thumbnail = thumbnailUrl;
            return this;
        }

        public Builder image(String imageUrl) {
            this.image = imageUrl;
            return this;
        }

        public Builder field(String name, String value, boolean inline) {
            this.fields.add(new Field(name, value, inline));
            return this;
        }

        public Builder field(String name, String value) {
            return field(name, value, false);
        }

        public Builder footer(String text) {
            this.footer = new Footer(text, null);
            return this;
        }

        public Builder footer(String text, String iconUrl) {
            this.footer = new Footer(text, iconUrl);
            return this;
        }

        public Builder timestamp(Instant timestamp) {
            this.timestamp = timestamp;
            return this;
        }

        public Builder timestampNow() {
            this.timestamp = Instant.now();
            return this;
        }

        public Embed build() {
            return new Embed(title, description, url, color, author, thumbnail, image, fields, footer, timestamp);
        }
    }
}
