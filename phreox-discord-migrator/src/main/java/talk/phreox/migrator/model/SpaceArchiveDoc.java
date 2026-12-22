package talk.phreox.migrator.model;

import java.util.List;
import java.util.Map;

/** Portable {@code phreox-space-archive} v1 JSON document compatible with Phreox Space Import. */
public record SpaceArchiveDoc(
        String format,
        int version,
        long exportedAt,
        ArchiveMetadata metadata,
        List<PhreoxCategory> categories,
        List<PhreoxRole> roles,
        Map<String, List<PhreoxOverride>> channelOverrides,
        List<PhreoxEmoji> emojis
) {

    public static final String FORMAT = "phreox-space-archive";
    public static final int VERSION = 1;

    public record ArchiveMetadata(
            String name,
            String description,
            String color,
            String logo,
            String visibility
    ) {
    }

    public static SpaceArchiveDoc fromSpaceDoc(SpaceDoc document, long exportedAt) {
        var space = document.space();
        var server = document.server();
        var name = firstNonBlank(server.name(), space.name(), "Migrated Space");
        var description = firstNonBlank(server.description(), space.description(), "");
        var color = firstNonBlank(space.color(), "");
        var logo = firstNonBlank(server.logo(), space.logo(), "");
        var visibility = firstNonBlank(server.visibility(), space.visibility(), "private");
        var categories = server.layout() != null && !server.layout().isEmpty() ? server.layout() : space.categories();
        var roles = server.roles() == null ? List.<PhreoxRole>of() : server.roles();
        var overrides = server.channelOverrides() == null ? Map.<String, List<PhreoxOverride>>of() : server.channelOverrides();
        var emojis = server.emojis() == null ? List.<PhreoxEmoji>of() : server.emojis();

        return new SpaceArchiveDoc(
                FORMAT,
                VERSION,
                exportedAt,
                new ArchiveMetadata(name, description, color, logo, visibility),
                categories,
                roles,
                overrides,
                emojis
        );
    }

    private static String firstNonBlank(String... values) {
        for (var value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }

        return "";
    }
}
