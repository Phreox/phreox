package talk.phreox.migrator.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

/** A Phreox role with TeamSpeak-style powers and tri-state permissions. */
public record PhreoxRole(
        String id,
        String name,
        String color,
        int power,
        int modifyPower,
        int talkPower,
        int joinPower,
        boolean skipChannelPower,
        boolean hoist,
        boolean mentionable,
        boolean profileBadge,
        Map<String, String> perms,
        @JsonInclude(JsonInclude.Include.NON_NULL) String system
) {
}
