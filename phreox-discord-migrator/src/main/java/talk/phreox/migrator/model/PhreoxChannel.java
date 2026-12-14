package talk.phreox.migrator.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A single channel inside a Phreox category. */
public record PhreoxChannel(
        String id,
        String name,
        String topic,
        String kind,
        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean nsfw,
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer userLimit
) {
}
