package talk.phreox.bot.client;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * Wire definition of a native bot slash command registered with a Phreox space.
 */
public record CommandDefinition(String name, String description, List<OptionDefinition> options) {

    public record OptionDefinition(String name, String description, String type, boolean required) {

        public OptionDefinition {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("Option name must not be blank");
            }
            if (type == null || type.isBlank()) {
                throw new IllegalArgumentException("Option type must not be blank");
            }
            description = description == null ? "" : description;
        }

        public ObjectNode toJson(ObjectMapper mapper) {
            var node = mapper.createObjectNode();
            node.put("name", name);
            node.put("description", description);
            node.put("type", type);
            node.put("required", required);
            return node;
        }
    }

    public CommandDefinition {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Command name must not be blank");
        }
        description = description == null ? "" : description;
        options = options == null ? List.of() : List.copyOf(options);
    }

    public ObjectNode toJson(ObjectMapper mapper) {
        var node = mapper.createObjectNode();
        node.put("name", name);
        node.put("description", description);

        var array = node.putArray("options");
        for (var option : options) {
            array.add(option.toJson(mapper));
        }

        return node;
    }
}
