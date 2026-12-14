package talk.phreox.migrator.discord;

import net.dv8tion.jda.api.entities.channel.ChannelType;

import java.util.List;

/** Immutable read-only snapshot of a Discord guild channel. */
public record DiscordChannel(
        String id,
        String name,
        String topic,
        ChannelType type,
        int position,
        boolean nsfw,
        int userLimit,
        List<DiscordRoleOverride> roleOverrides
) {
}
