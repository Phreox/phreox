package talk.phreox.migrator.mapping;

import talk.phreox.migrator.discord.DiscordEmoji;
import talk.phreox.migrator.discord.DiscordSnapshot;
import talk.phreox.migrator.model.PhreoxEmoji;
import talk.phreox.migrator.model.ServerState;
import talk.phreox.migrator.model.SpaceBase;
import talk.phreox.migrator.model.SpaceDoc;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Converts a read-only {@link DiscordSnapshot} into a Phreox {@link SpaceDoc}. */
public final class DiscordToPhreoxMapper {

    private static final String DEFAULT_VISIBILITY = "private";
    private static final String DEFAULT_HOSTING = "cluster";
    private static final String DEFAULT_COLOR = "#5865f2";
    private static final int MAX_EMOJI_NAME = 32;

    private final RoleMapper roleMapper;
    private final LayoutMapper layoutMapper;

    public DiscordToPhreoxMapper() {
        var permissionMapper = new PermissionMapper();
        this.roleMapper = new RoleMapper(permissionMapper);
        this.layoutMapper = new LayoutMapper(permissionMapper);
    }

    public SpaceDoc map(DiscordSnapshot snapshot, String ownerId, String logoDataUrl) {
        return map(snapshot, ownerId, logoDataUrl, Map.of());
    }

    public SpaceDoc map(DiscordSnapshot snapshot, String ownerId, String logoDataUrl, Map<String, String> emojiDataUrls) {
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
        var mappedEmojis = mapEmojis(snapshot.emojis(), emojiDataUrls, idGenerator);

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
                layoutResult.channelOverrides(),
                mappedEmojis
        );

        return new SpaceDoc(space, server);
    }

    private static List<PhreoxEmoji> mapEmojis(
            List<DiscordEmoji> discordEmojis,
            Map<String, String> emojiDataUrls,
            DeterministicIdGenerator idGenerator
    ) {
        if (discordEmojis == null || discordEmojis.isEmpty()) {
            return List.of();
        }

        var downloaded = emojiDataUrls == null ? Map.<String, String>of() : emojiDataUrls;
        var usedNames = new HashSet<String>();
        var result = new ArrayList<PhreoxEmoji>();

        for (var emoji : discordEmojis) {
            if (emoji == null) {
                continue;
            }

            var src = downloaded.get(emoji.id());

            if ((src == null || src.isBlank()) && emoji.imageUrl() != null && emoji.imageUrl().startsWith("data:")) {
                src = emoji.imageUrl();
            }

            if (src == null || src.isBlank()) {
                continue;
            }

            var baseName = sanitizeEmojiName(emoji.name());
            var uniqueName = baseName;
            var suffix = 2;

            while (!usedNames.add(uniqueName)) {
                var tag = "_" + suffix++;
                var cut = Math.min(baseName.length(), MAX_EMOJI_NAME - tag.length());
                uniqueName = baseName.substring(0, cut) + tag;
            }

            var emojiId = idGenerator.generate("emoji", emoji.id());
            result.add(new PhreoxEmoji(emojiId, uniqueName, src));
        }

        return List.copyOf(result);
    }

    static String sanitizeEmojiName(String raw) {
        var cleaned = new StringBuilder();

        if (raw != null) {
            var lower = raw.toLowerCase(Locale.ROOT);

            for (var i = 0; i < lower.length() && cleaned.length() < MAX_EMOJI_NAME; i++) {
                var c = lower.charAt(i);

                if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_') {
                    cleaned.append(c);
                }
            }
        }

        while (cleaned.length() < 2) {
            cleaned.append('e');
        }

        return cleaned.toString();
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
