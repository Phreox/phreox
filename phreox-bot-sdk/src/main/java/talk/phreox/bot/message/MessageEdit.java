package talk.phreox.bot.message;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Payload for editing an existing Phreox message's text, embeds, or interactive component rows.
 */
public record MessageEdit(
        String content,
        List<Embed> embeds,
        List<ActionRow> components
) {

    private static final ObjectMapper DEFAULT_MAPPER = new ObjectMapper();

    public MessageEdit {
        embeds = embeds == null ? null : List.copyOf(embeds);
        components = components == null ? null : List.copyOf(components);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static MessageEdit of(String content) {
        return builder().content(content).build();
    }

    public ObjectNode toJson() {
        return toJson(DEFAULT_MAPPER);
    }

    public ObjectNode toJson(ObjectMapper mapper) {
        var node = mapper.createObjectNode();

        if (content != null) {
            node.put("content", content);
        }
        if (embeds != null) {
            var embedArray = node.putArray("embeds");
            for (var embed : embeds) {
                embedArray.add(embed.toJson(mapper));
            }
        }
        if (components != null) {
            var rowArray = node.putArray("components");
            for (var row : components) {
                rowArray.add(row.toJson(mapper));
            }
        }

        return node;
    }

    public static final class Builder {

        private String content;
        private List<Embed> embeds;
        private List<ActionRow> components;

        public Builder content(String content) {
            this.content = content;
            return this;
        }

        public Builder embed(Embed embed) {
            if (embed == null) {
                return this;
            }
            if (this.embeds == null) {
                this.embeds = new ArrayList<>();
            }
            this.embeds.add(embed);
            return this;
        }

        public Builder embeds(List<Embed> embeds) {
            this.embeds = embeds == null ? null : new ArrayList<>(embeds);
            return this;
        }

        public Builder row(ActionRow row) {
            if (row == null) {
                return this;
            }
            if (this.components == null) {
                this.components = new ArrayList<>();
            }
            this.components.add(row);
            return this;
        }

        public Builder row(Component... components) {
            return row(ActionRow.of(components));
        }

        public Builder clearComponents() {
            this.components = List.of();
            return this;
        }

        public MessageEdit build() {
            return new MessageEdit(content, embeds, components);
        }
    }
}
