package talk.phreox.migrator.mapping;

import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import org.junit.jupiter.api.Test;
import talk.phreox.migrator.cli.CliParser;
import talk.phreox.migrator.discord.DiscordCategory;
import talk.phreox.migrator.discord.DiscordChannel;
import talk.phreox.migrator.discord.DiscordEmoji;
import talk.phreox.migrator.discord.DiscordRole;
import talk.phreox.migrator.discord.DiscordSnapshot;
import talk.phreox.migrator.model.SpaceArchiveDoc;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscordToPhreoxMapperTest {

    private final DiscordToPhreoxMapper mapper = new DiscordToPhreoxMapper();
    private final ObjectMapper jsonMapper = new ObjectMapper();

    @Test
    void serializesCompleteSpaceDocMatchingPhreoxSchema() {
        var snapshot = new DiscordSnapshot(
                "999",
                "Phreox Gaming Hub",
                "Official community server",
                null,
                List.of(
                        new DiscordRole("1", "@everyone", 0, true, "", false, false, Set.of(Permission.VIEW_CHANNEL)),
                        new DiscordRole("2", "Founder", 5, false, "#ffaa00", true, true, Set.of(Permission.ADMINISTRATOR))
                ),
                List.of(
                        new DiscordCategory(
                                "10",
                                "General",
                                0,
                                List.of(new DiscordChannel("100", "chat", "Main chat", ChannelType.TEXT, 0, false, 0, List.of())),
                                List.of()
                        )
                ),
                List.of()
        );

        var doc = mapper.map(snapshot, "owner-uuid-123", "data:image/png;base64,AAAA");
        var tree = jsonMapper.readTree(jsonMapper.writeValueAsString(doc));

        assertEquals("Phreox Gaming Hub", tree.path("space").path("name").asString());
        assertEquals("PGH", tree.path("space").path("initials").asString());
        assertEquals("private", tree.path("space").path("visibility").asString());
        assertEquals("cluster", tree.path("space").path("hosting").asString());
        assertEquals("data:image/png;base64,AAAA", tree.path("space").path("logo").asString());
        assertEquals("owner-uuid-123", tree.path("server").path("owners").get(0).asString());
        assertEquals(2, tree.path("server").path("roles").size());
        assertEquals("everyone", tree.path("server").path("roles").get(1).path("system").asString());
        assertFalse(tree.path("server").path("layout").get(0).has("loose"));
    }

    @Test
    void parsesCliFlagsWithEnvironmentFallbacks() {
        var env = Map.of(
                "DISCORD_TOKEN", "env-discord",
                "DISCORD_GUILD_ID", "12345",
                "PHREOX_SERVICE_URL", "https://phreox.example",
                "PHREOX_TOKEN", "env-phreox"
        );

        var config = CliParser.parse(new String[]{"--dry-run", "--guild-id", "67890"}, env);

        assertEquals("env-discord", config.discordToken());
        assertEquals("67890", config.guildId());
        assertTrue(config.dryRun());
        CliParser.validate(config);

        assertEquals(
                "https://discord.com/oauth2/authorize?client_id=42&scope=bot&permissions=1024",
                CliParser.readOnlyInviteUrl("42")
        );

        var missing = CliParser.parse(new String[]{}, Map.of());
        assertThrows(IllegalArgumentException.class, () -> CliParser.validate(missing));

        var archiveCfg = CliParser.parse(new String[]{"--format", "archive", "--skip-emojis"}, env);
        assertTrue(archiveCfg.isArchiveFormat());
        assertTrue(archiveCfg.skipEmojis());
        CliParser.validate(archiveCfg);

        assertThrows(IllegalArgumentException.class, () -> CliParser.parse(new String[]{"--format", "xml"}, env));
    }

    @Test
    void mapsCustomEmojisAndExportsPhreoxSpaceArchiveV1() {
        var snapshot = new DiscordSnapshot(
                "999",
                "Stage & Emoji Guild",
                "Guild with custom emojis and a stage",
                null,
                List.of(
                        new DiscordRole("1", "@everyone", 0, true, "", false, false, Set.of(Permission.VIEW_CHANNEL))
                ),
                List.of(
                        new DiscordCategory(
                                "10",
                                "Events",
                                0,
                                List.of(new DiscordChannel("101", "Town Hall", "", ChannelType.STAGE, 0, false, 50, List.of())),
                                List.of()
                        )
                ),
                List.of(),
                List.of(
                        new DiscordEmoji("e1", "Party-Parrot!", "https://cdn.discordapp.com/emojis/e1.gif", true),
                        new DiscordEmoji("e2", "partyparrot", "data:image/png;base64,BBBB", false)
                )
        );

        var doc = mapper.map(snapshot, null, "data:image/png;base64,AAAA", Map.of("e1", "data:image/gif;base64,CCCC"));
        assertEquals(2, doc.server().emojis().size());
        assertEquals("partyparrot", doc.server().emojis().get(0).name());
        assertEquals("data:image/gif;base64,CCCC", doc.server().emojis().get(0).src());
        assertEquals("partyparrot_2", doc.server().emojis().get(1).name());
        assertEquals("stage", doc.server().layout().get(0).channels().get(0).kind());

        var archive = SpaceArchiveDoc.fromSpaceDoc(doc, 1_700_000_000_000L);
        var tree = jsonMapper.readTree(jsonMapper.writeValueAsString(archive));

        assertEquals("phreox-space-archive", tree.path("format").asString());
        assertEquals(1, tree.path("version").asInt());
        assertEquals(1_700_000_000_000L, tree.path("exportedAt").asLong());
        assertEquals("Stage & Emoji Guild", tree.path("metadata").path("name").asString());
        assertEquals(1, tree.path("categories").size());
        assertEquals("stage", tree.path("categories").get(0).path("channels").get(0).path("kind").asString());
        assertEquals(2, tree.path("emojis").size());
    }
}
