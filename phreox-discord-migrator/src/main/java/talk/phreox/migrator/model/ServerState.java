package talk.phreox.migrator.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;

/** Server settings, layout, roles, channel overrides, and custom emojis of a Phreox space. */
public record ServerState(
        String name,
        String description,
        String visibility,
        @JsonInclude(JsonInclude.Include.NON_NULL) String logo,
        List<String> owners,
        List<PhreoxCategory> layout,
        List<PhreoxRole> roles,
        Map<String, List<String>> memberRoles,
        Map<String, List<PhreoxOverride>> channelOverrides,
        List<PhreoxEmoji> emojis
) {

    public ServerState {
        emojis = emojis == null ? List.of() : List.copyOf(emojis);
    }

    public ServerState(
            String name,
            String description,
            String visibility,
            String logo,
            List<String> owners,
            List<PhreoxCategory> layout,
            List<PhreoxRole> roles,
            Map<String, List<String>> memberRoles,
            Map<String, List<PhreoxOverride>> channelOverrides) {
        this(name, description, visibility, logo, owners, layout, roles, memberRoles, channelOverrides, List.of());
    }
}
