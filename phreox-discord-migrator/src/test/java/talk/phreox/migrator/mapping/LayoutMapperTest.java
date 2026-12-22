package talk.phreox.migrator.mapping;

import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import org.junit.jupiter.api.Test;
import talk.phreox.migrator.discord.DiscordCategory;
import talk.phreox.migrator.discord.DiscordChannel;
import talk.phreox.migrator.discord.DiscordRoleOverride;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LayoutMapperTest {

    private final LayoutMapper layoutMapper = new LayoutMapper(new PermissionMapper());

    @Test
    void mapsTopLevelCategoriesChannelsAndRoleOverrides() {
        var roleIdMap = Map.of(
                "100", "everyone",
                "200", "role-aabbcc"
        );

        var topChannels = List.of(
                new DiscordChannel(
                        "11",
                        "announcements",
                        "News feed",
                        ChannelType.NEWS,
                        1,
                        false,
                        0,
                        List.of(new DiscordRoleOverride("100", Set.of(), Set.of(Permission.MESSAGE_SEND)))
                ),
                new DiscordChannel("10", "welcome", "Start here", ChannelType.TEXT, 0, false, 0, List.of())
        );

        var categories = List.of(
                new DiscordCategory(
                        "202",
                        "Voice",
                        2,
                        List.of(
                                new DiscordChannel("22", "Stage", "", ChannelType.STAGE, 1, false, 25, List.of()),
                                new DiscordChannel("21", "Lobby", "", ChannelType.VOICE, 0, false, 0, List.of())
                        ),
                        List.of()
                ),
                new DiscordCategory(
                        "201",
                        "Community",
                        1,
                        List.of(
                                new DiscordChannel("32", "ideas", "Share ideas", ChannelType.FORUM, 1, true, 0, List.of()),
                                new DiscordChannel("31", "general", "Chat", ChannelType.TEXT, 0, false, 0, List.of()),
                                new DiscordChannel("33", "media", "Screenshots", ChannelType.MEDIA, 2, false, 0, List.of())
                        ),
                        List.of(new DiscordRoleOverride("200", Set.of(Permission.VIEW_CHANNEL), Set.of()))
                )
        );

        var result = layoutMapper.map(topChannels, categories, roleIdMap, new DeterministicIdGenerator());
        var layout = result.layout();

        assertEquals(3, layout.size());

        var top = layout.get(0);
        assertEquals("__top", top.id());
        assertEquals("", top.name());
        assertEquals(Boolean.TRUE, top.loose());
        assertEquals(2, top.channels().size());
        assertEquals("welcome", top.channels().get(0).name());
        assertEquals("text", top.channels().get(0).kind());
        assertEquals("announcements", top.channels().get(1).name());
        assertEquals("announcement", top.channels().get(1).kind());
        assertTrue(top.channels().get(1).id().matches("^ch-[0-9a-f]{6}$"));

        var community = layout.get(1);
        assertTrue(community.id().matches("^cat-[0-9a-f]{6}$"));
        assertEquals("Community", community.name());
        assertNull(community.loose());
        assertEquals("general", community.channels().get(0).name());
        assertEquals("ideas", community.channels().get(1).name());
        assertEquals("forum", community.channels().get(1).kind());
        assertEquals(Boolean.TRUE, community.channels().get(1).nsfw());
        assertEquals("forum", community.channels().get(2).kind());

        var voice = layout.get(2);
        assertEquals("Voice", voice.name());
        assertEquals("voice", voice.channels().get(0).kind());
        assertNull(voice.channels().get(0).userLimit());
        assertEquals("stage", voice.channels().get(1).kind());
        assertEquals(25, voice.channels().get(1).userLimit());

        var announcementOverrides = result.channelOverrides().get(top.channels().get(1).id());
        assertNotNull(announcementOverrides);
        assertEquals(1, announcementOverrides.size());
        assertEquals("role", announcementOverrides.get(0).type());
        assertEquals("everyone", announcementOverrides.get(0).id());
        assertEquals("deny", announcementOverrides.get(0).perms().get("sendMessages"));

        var communityOverrides = result.channelOverrides().get(community.id());
        assertNotNull(communityOverrides);
        assertEquals("role-aabbcc", communityOverrides.get(0).id());
        assertEquals("allow", communityOverrides.get(0).perms().get("viewChannels"));
    }
}
