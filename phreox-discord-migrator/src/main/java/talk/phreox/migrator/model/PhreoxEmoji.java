package talk.phreox.migrator.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A custom emoji in a Phreox space ({@code :name:} -> data URL {@code src}). */
public record PhreoxEmoji(
        @JsonInclude(JsonInclude.Include.NON_NULL) String id,
        String name,
        String src
) {
}
