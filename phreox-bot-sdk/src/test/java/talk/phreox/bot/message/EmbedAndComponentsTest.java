package talk.phreox.bot.message;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmbedAndComponentsTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void embedBuilderSerializesAllFieldsToJson() {
        var timestamp = Instant.parse("2026-12-17T12:00:00Z");
        var embed = Embed.builder()
                .title("Welcome to Phreox HQ")
                .description("Official community space")
                .url("https://phreox.talk")
                .color("#FF5A1F")
                .author("Ignis", "https://phreox.com", "https://phreox.com/icon.png")
                .thumbnail("https://phreox.com/thumb.png")
                .image("https://phreox.com/banner.png")
                .field("Status", "Online", true)
                .field("Version", "0.2.7", true)
                .footer("Phreox HQ", "https://phreox.com/footer.png")
                .timestamp(timestamp)
                .build();

        var json = embed.toJson(mapper);

        assertEquals("Welcome to Phreox HQ", json.path("title").asString());
        assertEquals("Official community space", json.path("description").asString());
        assertEquals(0xFF5A1F, json.path("color").asInt());
        assertEquals("Ignis", json.path("author").path("name").asString());
        assertEquals("https://phreox.com/thumb.png", json.path("thumbnail").path("url").asString());
        assertEquals("https://phreox.com/banner.png", json.path("image").path("url").asString());
        assertEquals(2, json.path("fields").size());
        assertTrue(json.path("fields").get(0).path("inline").asBoolean());
        assertEquals("Phreox HQ", json.path("footer").path("text").asString());
        assertEquals("2026-12-17T12:00:00Z", json.path("timestamp").asString());
    }

    @Test
    void buttonsAndSelectMenusValidateAndSerializeInActionRows() {
        var primary = Button.primary("ignis:roles", "Roles").withEmoji("🔥");
        var link = Button.link("https://phreox.talk", "Website");
        var row = ActionRow.of(primary, link);
        var rowJson = row.toJson(mapper);

        assertEquals("action_row", rowJson.path("type").asString());
        assertEquals(2, rowJson.path("components").size());
        assertEquals("primary", rowJson.path("components").get(0).path("style").asString());
        assertEquals("ignis:roles", rowJson.path("components").get(0).path("customId").asString());
        assertEquals("link", rowJson.path("components").get(1).path("style").asString());
        assertEquals("https://phreox.talk", rowJson.path("components").get(1).path("url").asString());

        var select = SelectMenu.builder("ignis:platform")
                .placeholder("Pick your platforms")
                .minValues(1)
                .maxValues(2)
                .option("Linux", "linux", "Penguin power")
                .option("Windows", "windows")
                .build();
        var selectRow = ActionRow.of(select).toJson(mapper);
        assertEquals("select", selectRow.path("components").get(0).path("type").asString());
        assertEquals(2, selectRow.path("components").get(0).path("options").size());

        assertThrows(IllegalArgumentException.class, () -> ActionRow.of(select, primary));
        assertThrows(IllegalArgumentException.class, () -> new Button(Button.Style.LINK, "id", "Bad", null, null, false));
        assertThrows(IllegalArgumentException.class, () -> new Button(Button.Style.PRIMARY, null, "Bad", null, null, false));
    }

    @Test
    void messageCreateOmitsEmptyFieldsForBackwardsCompatiblePlainText() {
        var plain = MessageCreate.of("pong").toJson(mapper);
        assertEquals("{\"content\":\"pong\"}", plain.toString());

        var rich = MessageCreate.builder()
                .content("Hello")
                .embed(Embed.builder().title("Card").build())
                .row(Button.success("ok", "Confirm"))
                .replyTo("msg-1")
                .ephemeral(true)
                .build()
                .toJson(mapper);

        assertEquals("Hello", rich.path("content").asString());
        assertEquals(1, rich.path("embeds").size());
        assertEquals(1, rich.path("components").size());
        assertEquals("msg-1", rich.path("replyTo").asString());
        assertTrue(rich.path("ephemeral").asBoolean());
        assertFalse(MessageEdit.of("updated").toJson(mapper).has("embeds"));
    }
}
