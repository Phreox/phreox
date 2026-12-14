package talk.phreox.migrator.discord;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.PermissionOverride;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.attribute.IAgeRestrictedChannel;
import net.dv8tion.jda.api.entities.channel.attribute.ICategorizableChannel;
import net.dv8tion.jda.api.entities.channel.attribute.IPermissionContainer;
import net.dv8tion.jda.api.entities.channel.attribute.IPositionableChannel;
import net.dv8tion.jda.api.entities.channel.attribute.IPostContainer;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.StageChannel;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.entities.channel.middleman.StandardGuildMessageChannel;
import net.dv8tion.jda.api.requests.GatewayIntent;
import net.dv8tion.jda.api.utils.ChunkingFilter;
import net.dv8tion.jda.api.utils.MemberCachePolicy;
import net.dv8tion.jda.api.utils.cache.CacheFlag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import talk.phreox.migrator.cli.CliParser;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Strictly read-only Discord guild reader backed by JDA 5.
 * Requests zero optional/privileged intents ({@code EnumSet.noneOf(GatewayIntent.class)});
 * JDA automatically includes only the core non-privileged guild metadata intent.
 */
public final class DiscordGuildReader {

    private static final Logger LOGGER = LoggerFactory.getLogger(DiscordGuildReader.class);
    private static final EnumSet<GatewayIntent> READ_ONLY_INTENTS = EnumSet.noneOf(GatewayIntent.class);

    public DiscordSnapshot read(String token, String guildId) throws InterruptedException {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Discord bot token is required");
        }

        if (guildId == null || guildId.isBlank()) {
            throw new IllegalArgumentException("Discord guild ID is required");
        }

        var jda = connectReadOnly(token);

        try {
            var guild = jda.getGuildById(guildId);

            if (guild == null) {
                var inviteUrl = CliParser.readOnlyInviteUrl(jda.getSelfUser().getApplicationId());
                throw new IllegalStateException(
                        "Guild " + guildId + " was not found in the bot's guilds. "
                                + "Ensure the bot is invited with read-only permission VIEW_CHANNEL (1024): " + inviteUrl
                );
            }

            LOGGER.info("Connected read-only to Discord guild '{}' ({})", guild.getName(), guild.getId());
            return snapshotOf(guild);
        } finally {
            jda.shutdownNow();
        }
    }

    private JDA connectReadOnly(String token) throws InterruptedException {
        // Zero privileged or optional intents: JDA's built-in core GUILDS intent provides guild/role/channel metadata.
        var jda = JDABuilder.createLight(token, READ_ONLY_INTENTS)
                .setMemberCachePolicy(MemberCachePolicy.NONE)
                .setChunkingFilter(ChunkingFilter.NONE)
                .disableCache(EnumSet.allOf(CacheFlag.class))
                .setAutoReconnect(false)
                .build();

        jda.awaitReady();
        return jda;
    }

    private DiscordSnapshot snapshotOf(Guild guild) {
        var roles = guild.getRoles().stream()
                .map(this::toRole)
                .toList();

        var categories = guild.getCategories().stream()
                .map(this::toCategory)
                .toList();

        var topLevelChannels = new ArrayList<DiscordChannel>();

        for (var channel : guild.getChannels()) {
            if (!(channel instanceof ICategorizableChannel categorizable)) {
                continue;
            }

            if (categorizable.getParentCategory() != null) {
                continue;
            }

            topLevelChannels.add(toChannel(channel));
        }

        var description = guild.getDescription() == null ? "" : guild.getDescription();

        return new DiscordSnapshot(
                guild.getId(),
                guild.getName(),
                description,
                guild.getIconUrl(),
                roles,
                categories,
                List.copyOf(topLevelChannels)
        );
    }

    private DiscordRole toRole(Role role) {
        var colorRaw = role.getColorRaw();
        var colorHex = colorRaw == Role.DEFAULT_COLOR_RAW ? "" : String.format("#%06x", colorRaw & 0xFFFFFF);

        return new DiscordRole(
                role.getId(),
                role.getName(),
                role.getPositionRaw(),
                role.isPublicRole(),
                colorHex,
                role.isHoisted(),
                role.isMentionable(),
                Set.copyOf(role.getPermissions())
        );
    }

    private DiscordCategory toCategory(Category category) {
        var channels = category.getChannels().stream()
                .map(this::toChannel)
                .toList();

        var overrides = toOverrides(category.getRolePermissionOverrides());

        return new DiscordCategory(
                category.getId(),
                category.getName(),
                category.getPositionRaw(),
                channels,
                overrides
        );
    }

    private DiscordChannel toChannel(GuildChannel channel) {
        var position = channel instanceof IPositionableChannel positioned ? positioned.getPositionRaw() : 0;
        var nsfw = channel instanceof IAgeRestrictedChannel restricted && restricted.isNSFW();
        var overrides = channel instanceof IPermissionContainer container
                ? toOverrides(container.getRolePermissionOverrides())
                : List.<DiscordRoleOverride>of();

        return new DiscordChannel(
                channel.getId(),
                channel.getName(),
                topicOf(channel),
                channel.getType(),
                position,
                nsfw,
                userLimitOf(channel),
                overrides
        );
    }

    private String topicOf(GuildChannel channel) {
        if (channel instanceof StandardGuildMessageChannel messageChannel) {
            return messageChannel.getTopic() == null ? "" : messageChannel.getTopic();
        }

        if (channel instanceof IPostContainer postContainer) {
            return postContainer.getTopic() == null ? "" : postContainer.getTopic();
        }

        return "";
    }

    private int userLimitOf(GuildChannel channel) {
        if (channel instanceof VoiceChannel voiceChannel) {
            return voiceChannel.getUserLimit();
        }

        if (channel instanceof StageChannel stageChannel) {
            return stageChannel.getUserLimit();
        }

        return 0;
    }

    private List<DiscordRoleOverride> toOverrides(List<PermissionOverride> overrides) {
        var result = new ArrayList<DiscordRoleOverride>();

        for (var override : overrides) {
            if (!override.isRoleOverride()) {
                continue;
            }

            result.add(new DiscordRoleOverride(
                    override.getId(),
                    Set.copyOf(override.getAllowed()),
                    Set.copyOf(override.getDenied())
            ));
        }

        return List.copyOf(result);
    }
}
