package talk.phreox.migrator.mapping;

import talk.phreox.migrator.discord.DiscordSnapshot;
import talk.phreox.migrator.model.ServerState;
import talk.phreox.migrator.model.SpaceBase;
import talk.phreox.migrator.model.SpaceDoc;

import java.util.List;
import java.util.Map;

/** Converts a read-only {@link DiscordSnapshot} into a Phreox {@link SpaceDoc}. */
public final class DiscordToPhreoxMapper {

    private static final String DEFAULT_VISIBILITY = "private";
    private static final String DEFAULT_HOSTING = "cluster";
    private static final String DEFAULT_COLOR = "#5865f2";

    private final RoleMapper roleMapper;
    private final LayoutMapper layoutMapper;

    public DiscordToPhreoxMapper() {
        var permissionMapper = new PermissionMapper();
        this.roleMapper = new RoleMapper(permissionMapper);
        this.layoutMapper = new LayoutMapper(permissionMapper);
    }

    public SpaceDoc map(DiscordSnapshot snapshot, String ownerId, String logoDataUrl) {
        if (snapshot == null) {
            throw new IllegalArgumentException("Discord snapshot is required");
        }

        var idGenerator = new DeterministicIdGenerator();
        var roleResult = roleMapper.map(snapshot.roles(), idGenerator);
        var layoutResult = layoutMapper.map(
                snapshot.topLevelChannels(),
                snapshot.categories(),
                roleResult.roleIdMap(),
                idGenerator
        );

        var name = snapshot.name() == null || snapshot.name().isBlank() ? "Migrated Space" : snapshot.name().trim();
        var description = snapshot.description() == null ? "" : snapshot.description().trim();
        var owners = ownerId == null || ownerId.isBlank() ? List.<String>of() : List.of(ownerId);

        var space = new SpaceBase(
                DEFAULT_VISIBILITY,
                DEFAULT_HOSTING,
                name,
                initialsOf(name),
                description,
                DEFAULT_COLOR,
                logoDataUrl,
                layoutResult.layout()
        );

        var server = new ServerState(
                name,
                description,
                DEFAULT_VISIBILITY,
                logoDataUrl,
                owners,
                layoutResult.layout(),
                roleResult.roles(),
                Map.of(),
                layoutResult.channelOverrides()
        );

        return new SpaceDoc(space, server);
    }

    static String initialsOf(String name) {
        var parts = name.trim().split("\\s+");
        var initials = new StringBuilder();

        for (var part : parts) {
            if (part.isEmpty()) {
                continue;
            }

            initials.append(Character.toUpperCase(part.charAt(0)));

            if (initials.length() == 3) {
                break;
            }
        }

        return initials.isEmpty() ? "SP" : initials.toString();
    }
}
