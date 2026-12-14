package talk.phreox.migrator.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/** A category (or the leading loose top-level container) in a Phreox space layout. */
public record PhreoxCategory(
        String id,
        String name,
        List<PhreoxChannel> channels,
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean loose
) {
}
