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

    @Test
    void entitySelectMenusAndRichModalsSerializeAllFieldTypes() throws Exception {
        var roleSelect = EntitySelectMenu.role("cfg:roles")
                .placeholder("Select roles")
                .minValues(1)
                .maxValues(4)
                .excludeEveryone(true)
                .build();
        var channelSelect = EntitySelectMenu.channel("cfg:channels")
                .channelTypes(ChannelType.TEXT, ChannelType.VOICE, ChannelType.FORUM)
                .maxValues(2)
                .build();
        var userSelect = EntitySelectMenu.user("cfg:users").maxValues(3).build();
        var mentionableSelect = EntitySelectMenu.mentionable("cfg:mentions").maxValues(2).build();

        assertEquals("role_select", roleSelect.toJson(mapper).path("type").asString());
        assertEquals("channel_select", channelSelect.toJson(mapper).path("type").asString());
        assertEquals(3, channelSelect.toJson(mapper).path("channelTypes").size());
        assertEquals("user_select", userSelect.toJson(mapper).path("type").asString());
        assertEquals("mentionable_select", mentionableSelect.toJson(mapper).path("type").asString());
        assertThrows(IllegalArgumentException.class, () -> ActionRow.of(roleSelect, Button.primary("b", "B")));

        var modal = Modal.builder("ignis:customizer", "Space Customizer")
                .description("Configure everything")
                .icon("mdi:tune-variant")
                .accentColor("#ff6b2c")
                .submitLabel("Save")
                .size(Modal.Size.LG)
                .field(ModalField.text("title", "Title").minLength(2).maxLength(60).required())
                .field(ModalField.paragraph("body", "Body").maxLength(2000))
                .field(ModalField.number("limit", "Limit").min(1).max(99).integer(true).defaultValue(10))
                .field(ModalField.slider("threshold", "Threshold", 1, 20).step(1).unit("/min").defaultValue(5))
                .field(ModalField.select("mode", "Mode").option("Fast", "fast").option("Strict", "strict"))
                .field(ModalField.roleSelect("roles", "Roles").maxValues(5))
                .field(ModalField.userSelect("users", "Users").maxValues(3))
                .field(ModalField.channelSelect("channels", "Channels").channelTypes(ChannelType.TEXT, ChannelType.FORUM).maxValues(2))
                .field(ModalField.mentionableSelect("targets", "Targets").maxValues(4))
                .field(ModalField.toggle("enabled", "Enabled").defaultValue(true))
                .field(ModalField.checkbox("agree", "Agree").required())
                .field(ModalField.color("color", "Color").defaultValue("#ff6b2c"))
                .field(ModalField.date("startDate", "Start Date"))
                .field(ModalField.datetime("eventAt", "Event Time"))
                .divider("Extra")
                .field(ModalField.info("Note", "Saved instantly").tone("info"))
                .build();

        var json = modal.toJson(mapper);
        assertEquals("ignis:customizer", json.path("customId").asString());
        assertEquals("lg", json.path("size").asString());
        assertEquals(16, json.path("fields").size());
        assertEquals("role_select", json.path("fields").get(5).path("type").asString());
        assertEquals("channel_select", json.path("fields").get(7).path("type").asString());
        assertEquals("forum", json.path("fields").get(7).path("channelTypes").get(1).asString());

        var submitEvent = new talk.phreox.bot.event.ModalSubmitEvent(
                "mdl-1", "int-1", "sp-1", "ch-1", "u-1", "ignis:customizer",
                mapper.readTree("{\"title\":\"Hi\",\"limit\":10,\"enabled\":true,\"roles\":[\"role:r1\",\"r2\"],\"users\":[\"user:u2\"],\"channels\":[\"ch-1\"]}"),
                mapper.readTree("{\"roles\":{\"r1\":{\"name\":\"Staff\"}}}"),
                mapper.createObjectNode());
        assertEquals("Hi", submitEvent.text("title", ""));
        assertEquals(10L, submitEvent.integer("limit").orElseThrow());
        assertTrue(submitEvent.bool("enabled"));
        assertEquals(java.util.List.of("r1", "r2"), submitEvent.roleIds("roles"));
        assertEquals(java.util.List.of("u2"), submitEvent.userIds("users"));
        assertEquals(java.util.List.of("ch-1"), submitEvent.channelIds("channels"));
        assertEquals("Staff", submitEvent.resolvedRoles().get("r1").path("name").asString());
    }
}
