package talk.phreox.migrator.mapping;

import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import org.junit.jupiter.api.Test;
import talk.phreox.migrator.cli.CliParser;
import talk.phreox.migrator.discord.DiscordCategory;
import talk.phreox.migrator.discord.DiscordChannel;
import talk.phreox.migrator.discord.DiscordRole;
import talk.phreox.migrator.discord.DiscordSnapshot;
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
    }
}
