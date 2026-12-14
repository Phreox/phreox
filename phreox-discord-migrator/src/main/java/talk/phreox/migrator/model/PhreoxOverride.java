package talk.phreox.migrator.model;

import java.util.Map;

/** A role or user permission override attached to a Phreox category or channel. */
public record PhreoxOverride(
        String type,
        String id,
        Map<String, String> perms
) {
}
