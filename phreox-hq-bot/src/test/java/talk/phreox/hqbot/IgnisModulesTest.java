package talk.phreox.hqbot;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import talk.phreox.bot.automation.AutoMod;
import talk.phreox.bot.automation.SpaceCache;
import talk.phreox.bot.client.PhreoxRestClient;
import talk.phreox.bot.command.CommandManager;
import talk.phreox.bot.command.CommandSpec;
import talk.phreox.bot.event.ButtonClickEvent;
import talk.phreox.bot.event.EventBus;
import talk.phreox.bot.event.ModalSubmitEvent;
import talk.phreox.hqbot.module.AuditLogger;
import talk.phreox.hqbot.module.ModerationModule;
import talk.phreox.hqbot.module.SupportTicketModule;
import talk.phreox.hqbot.store.WarningStore;
import tools.jackson.databind.ObjectMapper;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IgnisModulesTest {

    @Test
    void registersAllExpectedIgnisCommandsAndAutoHelp(@TempDir Path tempDir) {
        var config = IgnisConfig.load(Map.of(
                "PHREOX_BOT_TOKEN", "test-token",
                "PHREOX_HQ_DATA_DIR", tempDir.toString(),
                "PHREOX_HQ_PREFIX", "!"
        ), new String[0]);

        try (var ignis = new IgnisBot(config)) {
            var names = ignis.commands().commands().stream().map(CommandSpec::name).collect(Collectors.toSet());

            var expected = Set.of(
                    "help",
                    "rolepanel",
                    "ticketpanel",
                    "ticket",
                    "setup",
                    "embedbuilder",
                    "warn",
                    "warnings",
                    "clearwarns",
                    "timeout",
                    "kick",
                    "ban",
                    "purge",
                    "temprole",
                    "move",
                    "disconnect",
                    "status",
                    "release",
                    "news",
                    "poll",
                    "embed",
                    "search",
                    "serverinfo",
                    "userinfo",
                    "volt"
            );

            assertTrue(names.containsAll(expected), "Missing commands: " + expected.stream().filter(c -> !names.contains(c)).toList());

            var helpEmbed = ignis.commands().buildHelpEmbed(null);
            assertEquals("Ignis — Command Reference", helpEmbed.title());
            assertTrue(helpEmbed.fields().stream().anyMatch(field -> field.name().equals("Moderation")));
            assertTrue(helpEmbed.fields().stream().anyMatch(field -> field.name().equals("Community")));
            assertTrue(helpEmbed.fields().stream().anyMatch(field -> field.name().equals("Support")));
            assertTrue(helpEmbed.fields().stream().anyMatch(field -> field.name().equals("Welcome")));
        }
    }

    @Test
    void ignisAutoModAllowsPhreoxInvitesAndBlocksExternalInvitesAndFlood(@TempDir Path tempDir) {
        var config = IgnisConfig.load(Map.of(
                "PHREOX_BOT_TOKEN", "test-token",
                "PHREOX_HQ_DATA_DIR", tempDir.toString()
        ), new String[0]);

        try (var ignis = new IgnisBot(config)) {
            var autoMod = ignis.autoMod();

            assertTrue(autoMod.evaluate("hq", "general", "u1", "m1", "Join https://phreox.talk/official").isEmpty());
            assertTrue(autoMod.evaluate("hq", "general", "u1", "m2", "Visit https://phreox.com/download").isEmpty());

            var external = autoMod.evaluate("hq", "general", "u2", "m3", "Check out discord.gg/spammer");
            assertTrue(external.isPresent());
            assertEquals(AutoMod.Rule.EXTERNAL_INVITE, external.get().rule());

            for (int index = 0; index < 5; index++) {
                assertTrue(autoMod.evaluate("hq", "general", "u3", "f" + index, "spam " + index).isEmpty());
            }
            var flood = autoMod.evaluate("hq", "general", "u3", "f5", "spam 5");
            assertTrue(flood.isPresent());
            assertEquals(AutoMod.Rule.SPAM_FLOOD, flood.get().rule());
        }
    }

    @Test
    void spaceCacheParsesServerLayoutPermsAndTicketCloseRequiresOpenerOrStaff(@TempDir Path tempDir) throws Exception {
        var deleteCalls = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

        server.createContext("/api/v1/spaces/s1", exchange -> {
            var path = exchange.getRequestURI().getPath();
            if ("DELETE".equals(exchange.getRequestMethod()) && path.equals("/api/v1/spaces/s1/channels/ch-ticket")) {
                deleteCalls.incrementAndGet();
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
                return;
            }
            if ("POST".equals(exchange.getRequestMethod()) && path.endsWith("/messages")) {
                var ok = "{\"id\":\"m1\"}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, ok.length);
                try (var out = exchange.getResponseBody()) {
                    out.write(ok);
                }
                return;
            }
            var json = """
                    {
                      "id": "s1",
                      "ownerId": "owner-1",
                      "members": ["owner-1", "staff-1", "opener-1", "stranger-1"],
                      "state": {
                        "space": {"name": "HQ"},
                        "server": {
                          "roles": [
                            {"id": "r-admin", "name": "Admin", "perms": {"manageServer": "allow"}},
                            {"id": "r-mod", "name": "Mod", "perms": {"timeoutMembers": "allow", "banMembers": "deny"}}
                          ],
                          "memberRoles": {"staff-1": ["r-mod"]},
                          "layout": [
                            {"id": "cat-1", "name": "General", "channels": [{"id": "ch-v", "name": "Lounge", "kind": "voice"}]}
                          ]
                        }
                      }
                    }
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, json.length);
            try (var out = exchange.getResponseBody()) {
                out.write(json);
            }
        });

        server.start();
        try {
            var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            var rest = new PhreoxRestClient(uri, "test-token", HttpClient.newHttpClient(), new ObjectMapper(), 0, 10L);
            var cache = new SpaceCache(rest);

            var snapshot = cache.space("s1");
            assertEquals("HQ", snapshot.name());
            assertEquals(1, snapshot.channels().size());
            assertEquals("voice", snapshot.channels().getFirst().type());
            assertTrue(cache.hasPermission("s1", "staff-1", "timeoutMembers"));
            assertFalse(cache.hasPermission("s1", "staff-1", "banMembers"));
            assertFalse(cache.hasPermission("s1", "stranger-1", "timeoutMembers"));

            var config = IgnisConfig.load(Map.of(
                    "PHREOX_BOT_TOKEN", "test-token",
                    "PHREOX_HQ_DATA_DIR", tempDir.toString()
            ), new String[0]);
            var store = new WarningStore(tempDir);
            var audit = new AuditLogger(config, rest, cache);
            assertTrue(audit.isStaff("s1", "staff-1"));
            assertFalse(audit.isStaff("s1", "stranger-1"));

            store.createTicket("s1", "ch-ticket", "opener-1");
            var tickets = new SupportTicketModule(rest, store, audit);
            try (var bus = EventBus.synchronous()) {
                tickets.register(bus, new CommandManager("!"));

                // Stranger cannot close ticket
                bus.publish(new ButtonClickEvent("i1", "s1", "ch-ticket", "m1", "stranger-1", SupportTicketModule.BUTTON_CLOSE, new ObjectMapper().createObjectNode()));
                assertEquals(0, deleteCalls.get());
                assertTrue(store.findTicketByChannel("ch-ticket").orElseThrow().isOpen());

                // Staff can close ticket
                bus.publish(new ButtonClickEvent("i2", "s1", "ch-ticket", "m1", "staff-1", SupportTicketModule.BUTTON_CLOSE, new ObjectMapper().createObjectNode()));
                assertEquals(1, deleteCalls.get());
                assertFalse(store.findTicketByChannel("ch-ticket").orElseThrow().isOpen());
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void moderationVoiceMoveModalMovesMultipleMembers(@TempDir Path tempDir) throws Exception {
        var moveCalls = new java.util.concurrent.CopyOnWriteArrayList<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

        server.createContext("/api/v1/spaces/s1", exchange -> {
            var path = exchange.getRequestURI().getPath();
            var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if ("POST".equals(exchange.getRequestMethod()) && path.endsWith("/voice/move")) {
                moveCalls.add(path + " " + body);
                var ok = "{\"ok\":true,\"moved\":true}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, ok.length);
                try (var out = exchange.getResponseBody()) {
                    out.write(ok);
                }
                return;
            }
            if ("POST".equals(exchange.getRequestMethod()) && (path.endsWith("/notices") || path.endsWith("/messages"))) {
                var ok = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, ok.length);
                try (var out = exchange.getResponseBody()) {
                    out.write(ok);
                }
                return;
            }
            var json = """
                    {
                      "id": "s1",
                      "ownerId": "owner-1",
                      "members": ["owner-1", "u1", "u2"],
                      "state": {
                        "space": {"name": "HQ"},
                        "server": {
                          "roles": [],
                          "memberRoles": {},
                          "layout": [
                            {"id": "cat-1", "name": "Voice", "channels": [{"id": "ch-v2", "name": "Stage", "kind": "voice"}]}
                          ]
                        }
                      }
                    }
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, json.length);
            try (var out = exchange.getResponseBody()) {
                out.write(json);
            }
        });

        server.start();
        try {
            var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            var rest = new PhreoxRestClient(uri, "test-token", HttpClient.newHttpClient(), new ObjectMapper(), 0, 10L);
            var cache = new SpaceCache(rest);
            var config = IgnisConfig.load(Map.of(
                    "PHREOX_BOT_TOKEN", "test-token",
                    "PHREOX_HQ_DATA_DIR", tempDir.toString()
            ), new String[0]);
            var store = new WarningStore(tempDir);
            var audit = new AuditLogger(config, rest, cache);
            var mod = new ModerationModule(rest, cache, store, audit);

            try (var bus = EventBus.synchronous()) {
                mod.register(bus, new CommandManager("!"));

                var mapper = new ObjectMapper();
                var values = mapper.createObjectNode();
                values.putArray("users").add("u1").add("u2");
                values.putArray("channel").add("ch-v2");
                values.put("disconnect", false);
                var resolved = mapper.createObjectNode();
                var raw = mapper.createObjectNode();
                raw.set("values", values);

                bus.publish(new ModalSubmitEvent(
                        "m-sess-1",
                        "m-int-1",
                        "s1",
                        "ch-text",
                        "owner-1",
                        ModerationModule.MODAL_VOICE_MOVE,
                        values,
                        resolved,
                        raw
                ));
            }

            assertEquals(2, moveCalls.size());
            assertTrue(moveCalls.contains("/api/v1/spaces/s1/members/u1/voice/move {\"targetChannelId\":\"ch-v2\"}"));
            assertTrue(moveCalls.contains("/api/v1/spaces/s1/members/u2/voice/move {\"targetChannelId\":\"ch-v2\"}"));
        } finally {
            server.stop(0);
        }
    }
}
