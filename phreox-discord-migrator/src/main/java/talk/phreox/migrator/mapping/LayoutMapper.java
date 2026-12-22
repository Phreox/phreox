package talk.phreox.migrator.mapping;

import net.dv8tion.jda.api.entities.channel.ChannelType;
import talk.phreox.migrator.discord.DiscordCategory;
import talk.phreox.migrator.discord.DiscordChannel;
import talk.phreox.migrator.discord.DiscordRoleOverride;
import talk.phreox.migrator.model.PhreoxCategory;
import talk.phreox.migrator.model.PhreoxChannel;
import talk.phreox.migrator.model.PhreoxOverride;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Maps Discord categories, channels, and role permission overrides into a Phreox layout. */
public final class LayoutMapper {

    public static final String TOP_CATEGORY_ID = "__top";

    private static final Comparator<DiscordCategory> CATEGORY_ORDER = Comparator
            .comparingInt(DiscordCategory::position)
            .thenComparing(DiscordCategory::id);

    private static final Comparator<DiscordChannel> CHANNEL_ORDER = Comparator
            .comparingInt((DiscordChannel channel) -> isVoiceGroup(channel.type()) ? 1 : 0)
            .thenComparingInt(DiscordChannel::position)
            .thenComparing(DiscordChannel::id);

    private final PermissionMapper permissionMapper;

    public LayoutMapper(PermissionMapper permissionMapper) {
        this.permissionMapper = permissionMapper;
    }

    public record LayoutMappingResult(
            List<PhreoxCategory> layout,
            Map<String, List<PhreoxOverride>> channelOverrides
    ) {
    }

    public LayoutMappingResult map(
            List<DiscordChannel> topLevelChannels,
            List<DiscordCategory> categories,
            Map<String, String> roleIdMap,
            DeterministicIdGenerator idGenerator
    ) {
        var layout = new ArrayList<PhreoxCategory>();
        var channelOverrides = new LinkedHashMap<String, List<PhreoxOverride>>();

        var mappedTopChannels = mapChannels(topLevelChannels, roleIdMap, idGenerator, channelOverrides);

        if (!mappedTopChannels.isEmpty()) {
            layout.add(new PhreoxCategory(TOP_CATEGORY_ID, "", mappedTopChannels, true));
        }

        var sortedCategories = new ArrayList<>(categories);
        sortedCategories.sort(CATEGORY_ORDER);

        for (var category : sortedCategories) {
            var categoryId = idGenerator.generate("cat", category.id());
            var mappedChannels = mapChannels(category.channels(), roleIdMap, idGenerator, channelOverrides);

            layout.add(new PhreoxCategory(categoryId, category.name(), mappedChannels, null));
            recordOverrides(categoryId, category.roleOverrides(), roleIdMap, channelOverrides);
        }

        return new LayoutMappingResult(List.copyOf(layout), Collections.unmodifiableMap(channelOverrides));
    }

    public String mapChannelKind(ChannelType type) {
        if (type == null) {
            return null;
        }

        return switch (type) {
            case TEXT -> "text";
            case NEWS -> "announcement";
            case VOICE -> "voice";
            case STAGE -> "stage";
            case FORUM, MEDIA -> "forum";
            default -> null;
        };
    }

    private List<PhreoxChannel> mapChannels(
            List<DiscordChannel> channels,
            Map<String, String> roleIdMap,
            DeterministicIdGenerator idGenerator,
            Map<String, List<PhreoxOverride>> channelOverrides
    ) {
        var sorted = new ArrayList<>(channels);
        sorted.sort(CHANNEL_ORDER);

        var mapped = new ArrayList<PhreoxChannel>();

        for (var channel : sorted) {
            var kind = mapChannelKind(channel.type());

            if (kind == null) {
                continue;
            }

            var channelId = idGenerator.generate("ch", channel.id());
            var nsfw = channel.nsfw() ? Boolean.TRUE : null;
            var userLimit = ("voice".equals(kind) || "stage".equals(kind)) && channel.userLimit() > 0 ? channel.userLimit() : null;
            var topic = channel.topic() == null ? "" : channel.topic();

            mapped.add(new PhreoxChannel(channelId, channel.name(), topic, kind, nsfw, userLimit));
            recordOverrides(channelId, channel.roleOverrides(), roleIdMap, channelOverrides);
        }

        return List.copyOf(mapped);
    }

    private void recordOverrides(
            String targetId,
            List<DiscordRoleOverride> discordOverrides,
            Map<String, String> roleIdMap,
            Map<String, List<PhreoxOverride>> channelOverrides
    ) {
        if (discordOverrides == null || discordOverrides.isEmpty()) {
            return;
        }

        var mappedOverrides = new ArrayList<PhreoxOverride>();

        for (var override : discordOverrides) {
            var phreoxRoleId = roleIdMap.get(override.roleId());

            if (phreoxRoleId == null) {
                continue;
            }

            var perms = permissionMapper.mapChannelOverride(override.allowed(), override.denied());

            if (perms.isEmpty()) {
                continue;
            }

            mappedOverrides.add(new PhreoxOverride("role", phreoxRoleId, perms));
        }

        if (!mappedOverrides.isEmpty()) {
            channelOverrides.put(targetId, List.copyOf(mappedOverrides));
        }
    }

    private static boolean isVoiceGroup(ChannelType type) {
        return type == ChannelType.VOICE || type == ChannelType.STAGE;
    }
}
