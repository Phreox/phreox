package talk.phreox.migrator.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/** Base metadata and initial category layout of a Phreox space. */
public record SpaceBase(
        String visibility,
        String hosting,
        String name,
        String initials,
        String description,
        String color,
        @JsonInclude(JsonInclude.Include.NON_NULL) String logo,
        List<PhreoxCategory> categories
) {
}
