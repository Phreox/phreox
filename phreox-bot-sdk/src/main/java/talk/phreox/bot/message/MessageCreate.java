package talk.phreox.bot.message;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Outgoing message payload supporting text content, rich embeds, action rows, replies, and ephemeral delivery.
 */
public record MessageCreate(
        String content,
        List<Embed> embeds,
        List<ActionRow> components,
        String replyTo,
        boolean ephemeral
) {

    private static final ObjectMapper DEFAULT_MAPPER = new ObjectMapper();

    public MessageCreate {
        embeds = embeds == null ? List.of() : List.copyOf(embeds);
        components = components == null ? List.of() : List.copyOf(components);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static MessageCreate of(String content) {
        return builder().content(content).build();
    }

    public static MessageCreate of(Embed embed) {
        return builder().embed(embed).build();
    }

    public ObjectNode toJson() {
        return toJson(DEFAULT_MAPPER);
    }

    public ObjectNode toJson(ObjectMapper mapper) {
        var node = mapper.createObjectNode();

        if (content != null && !content.isEmpty()) {
            node.put("content", content);
        }
        if (!embeds.isEmpty()) {
            var embedArray = node.putArray("embeds");
            for (var embed : embeds) {
                embedArray.add(embed.toJson(mapper));
            }
        }
        if (!components.isEmpty()) {
            var rowArray = node.putArray("components");
            for (var row : components) {
                rowArray.add(row.toJson(mapper));
            }
        }
        if (replyTo != null && !replyTo.isBlank()) {
            node.put("replyTo", replyTo);
        }
        if (ephemeral) {
            node.put("ephemeral", true);
        }

        return node;
    }

    public static final class Builder {

        private String content = "";
        private final List<Embed> embeds = new ArrayList<>();
        private final List<ActionRow> components = new ArrayList<>();
        private String replyTo;
        private boolean ephemeral;

        public Builder content(String content) {
            this.content = content;
            return this;
        }

        public Builder embed(Embed embed) {
            if (embed != null) {
                this.embeds.add(embed);
            }
            return this;
        }

        public Builder embeds(List<Embed> embeds) {
            if (embeds != null) {
                this.embeds.addAll(embeds);
            }
            return this;
        }

        public Builder row(ActionRow row) {
            if (row != null) {
                this.components.add(row);
            }
            return this;
        }

        public Builder row(Component... components) {
            return row(ActionRow.of(components));
        }

        public Builder replyTo(String messageId) {
            this.replyTo = messageId;
            return this;
        }

        public Builder ephemeral(boolean ephemeral) {
            this.ephemeral = ephemeral;
            return this;
        }

        public MessageCreate build() {
            var hasContent = content != null && !content.isEmpty();
            if (!hasContent && embeds.isEmpty() && components.isEmpty()) {
                throw new IllegalArgumentException("MessageCreate requires content, an embed, or a component row");
            }
            return new MessageCreate(content, embeds, components, replyTo, ephemeral);
        }
    }
}
