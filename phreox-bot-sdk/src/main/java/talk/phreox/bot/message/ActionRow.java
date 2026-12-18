package talk.phreox.bot.message;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * Horizontal layout container holding up to 5 buttons or a single select menu.
 */
public record ActionRow(List<Component> components) {

    public static final int MAX_BUTTONS = 5;

    public ActionRow {
        if (components == null || components.isEmpty()) {
            throw new IllegalArgumentException("ActionRow must contain at least one component");
        }

        var hasSelect = components.stream().anyMatch(component -> component instanceof SelectMenu || component instanceof EntitySelectMenu);
        if (hasSelect && components.size() > 1) {
            throw new IllegalArgumentException("ActionRow with a SelectMenu or EntitySelectMenu cannot contain other components");
        }
        if (components.size() > MAX_BUTTONS) {
            throw new IllegalArgumentException("ActionRow supports at most " + MAX_BUTTONS + " components");
        }

        components = List.copyOf(components);
    }

    public static ActionRow of(Component... components) {
        return new ActionRow(List.of(components));
    }

    public static ActionRow of(List<Component> components) {
        return new ActionRow(components);
    }

    public ObjectNode toJson(ObjectMapper mapper) {
        var node = mapper.createObjectNode();

        node.put("type", "action_row");
        var items = node.putArray("components");
        for (var component : components) {
            items.add(component.toJson(mapper));
        }

        return node;
    }
}
