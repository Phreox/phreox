package talk.phreox.migrator.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;

/** Server settings, layout, roles, and channel overrides of a Phreox space. */
public record ServerState(
        String name,
        String description,
        String visibility,
        @JsonInclude(JsonInclude.Include.NON_NULL) String logo,
        List<String> owners,
        List<PhreoxCategory> layout,
        List<PhreoxRole> roles,
        Map<String, List<String>> memberRoles,
        Map<String, List<PhreoxOverride>> channelOverrides
) {
}
