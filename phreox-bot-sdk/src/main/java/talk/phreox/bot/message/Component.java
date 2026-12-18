package talk.phreox.bot.message;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Interactive message component placed inside an {@link ActionRow}.
 */
public sealed interface Component permits Button, SelectMenu, EntitySelectMenu {

    ObjectNode toJson(ObjectMapper mapper);
}
