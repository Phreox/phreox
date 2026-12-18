package talk.phreox.bot.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import talk.phreox.bot.event.ButtonClickEvent;
import talk.phreox.bot.event.EventBus;
import talk.phreox.bot.event.SelectMenuEvent;
import talk.phreox.bot.message.Button;
import talk.phreox.bot.message.Embed;
import talk.phreox.bot.message.MessageCreate;
import tools.jackson.databind.ObjectMapper;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PhreoxRestClientTest {

    @Test
    void retriesOnRateLimitAndSendsRichPayloads() throws Exception {
        var attempts = new AtomicInteger();
        var recordedBodies = new CopyOnWriteArrayList<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

        server.createContext("/api/v1/spaces/s1/channels/c1/messages", exchange -> {
            var count = attempts.incrementAndGet();
            var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            recordedBodies.add(body);

            if (count == 1) {
                var err = "{\"error\":\"rate limited\"}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(429, err.length);
                try (var out = exchange.getResponseBody()) {
                    out.write(err);
                }
                return;
            }

            var ok = "{\"id\":\"m-100\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, ok.length);
            try (var out = exchange.getResponseBody()) {
                out.write(ok);
            }
        });

        server.createContext("/api/v1/spaces/s1/members/u1/roles/r1", exchange -> {
            recordedBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });

        server.createContext("/api/v1/spaces/s1/commands", exchange -> {
            recordedBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });

        server.start();
        try {
            var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            var client = new PhreoxRestClient(uri, "test-token", HttpClient.newHttpClient(), new ObjectMapper(), 2, 10L);

            var response = client.sendMessage("s1", "c1", MessageCreate.builder()
                    .content("Check this")
                    .embed(Embed.builder().title("Alert").color(Embed.COLOR_EMBER).build())
                    .row(Button.primary("act:1", "Click"))
                    .build());

            assertEquals("m-100", response.path("id").asString());
            assertEquals(2, attempts.get());

            client.assignRole("s1", "u1", "r1", Duration.ofHours(2));
            assertTrue(recordedBodies.getLast().contains("\"ttlSeconds\":7200"));

            client.registerCommands("s1", List.of(new CommandDefinition("status", "Check status", List.of())));
            assertTrue(recordedBodies.getLast().contains("\"name\":\"status\""));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void matchesSpaceControllerRoutesMethodsAndPayloadFields() throws Exception {
        var recorded = new CopyOnWriteArrayList<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

        server.createContext("/api/v1/spaces/s1/search", exchange -> {
            recorded.add(exchange.getRequestMethod() + " " + exchange.getRequestURI());
            var ok = "{\"results\":[]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, ok.length);
            try (var out = exchange.getResponseBody()) {
                out.write(ok);
            }
        });

        server.createContext("/api/v1/spaces/s1/audit", exchange -> {
            recorded.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
            var ok = "[]".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, ok.length);
            try (var out = exchange.getResponseBody()) {
                out.write(ok);
            }
        });

        server.createContext("/api/v1/spaces/s1/channels/c1/messages/m1/embeds", exchange -> {
            var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            recorded.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath() + " " + body);
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });

        server.createContext("/api/v1/spaces/s1/members/u1/ban", exchange -> {
            var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            recorded.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath() + " " + body);
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });

        server.createContext("/api/v1/spaces/s1/members/u1/timeout", exchange -> {
            var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            recorded.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath() + " " + body);
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });

        server.createContext("/api/v1/spaces/s1/members/u1/voice/move", exchange -> {
            var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            recorded.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath() + " " + body);
            var ok = "{\"ok\":true,\"moved\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, ok.length);
            try (var out = exchange.getResponseBody()) {
                out.write(ok);
            }
        });

        server.start();
        try {
            var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            var client = new PhreoxRestClient(uri, "test-token", HttpClient.newHttpClient(), new ObjectMapper(), 0, 10L);

            client.searchMessages("s1", "hello", null, null, 5);
            client.auditLog("s1");
            client.suppressEmbeds("s1", "c1", "m1", true);
            client.banMember("s1", "u1", "spam", 1);
            client.unbanMember("s1", "u1");
            client.timeoutMember("s1", "u1", Duration.ofMinutes(10), "cool down");
            client.moveVoiceMember("s1", "u1", "ch-voice-2");
            client.disconnectVoiceMember("s1", "u1");

            assertTrue(recorded.stream().anyMatch(entry -> entry.startsWith("GET /api/v1/spaces/s1/search?q=hello")));
            assertTrue(recorded.contains("GET /api/v1/spaces/s1/audit"));
            assertTrue(recorded.stream().anyMatch(entry -> entry.equals("PATCH /api/v1/spaces/s1/channels/c1/messages/m1/embeds {\"suppressed\":true}")));
            assertTrue(recorded.stream().anyMatch(entry -> entry.startsWith("POST /api/v1/spaces/s1/members/u1/ban ") && entry.contains("\"reason\":\"spam\"")));
            assertTrue(recorded.stream().anyMatch(entry -> entry.startsWith("DELETE /api/v1/spaces/s1/members/u1/ban")));
            assertTrue(recorded.stream().anyMatch(entry -> entry.startsWith("POST /api/v1/spaces/s1/members/u1/timeout ") && entry.contains("\"durationSeconds\":600")));
            assertTrue(recorded.stream().anyMatch(entry -> entry.equals("POST /api/v1/spaces/s1/members/u1/voice/move {\"targetChannelId\":\"ch-voice-2\"}")));
            assertTrue(recorded.stream().anyMatch(entry -> entry.equals("POST /api/v1/spaces/s1/members/u1/voice/move {\"targetChannelId\":null}")));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void gatewayEmitsButtonClickEventForButtonsAndSelectMenuEventForSelects() {
        var buttons = new CopyOnWriteArrayList<ButtonClickEvent>();
        var selects = new CopyOnWriteArrayList<SelectMenuEvent>();

        try (var bus = EventBus.synchronous()) {
            bus.on(ButtonClickEvent.class, buttons::add);
            bus.on(SelectMenuEvent.class, selects::add);

            var rest = new PhreoxRestClient(URI.create("http://127.0.0.1:1"), "test-token");
            try (var gateway = new GatewayClient(rest, bus, "test-token", null)) {
                // Button click with explicit componentType="button" and no values
                gateway.handleFrame(new SseParser.SseFrame("1", "space.interaction",
                        "{\"spaceId\":\"s1\",\"channelId\":\"c1\",\"messageId\":\"m1\",\"userId\":\"u1\",\"customId\":\"btn:ok\",\"componentType\":\"button\"}"));
                // Legacy server payload with empty values array must still be treated as a button click
                gateway.handleFrame(new SseParser.SseFrame("2", "space.interaction",
                        "{\"spaceId\":\"s1\",\"channelId\":\"c1\",\"messageId\":\"m1\",\"userId\":\"u1\",\"customId\":\"btn:legacy\",\"values\":[]}"));
                // Select menu interaction with non-empty values
                gateway.handleFrame(new SseParser.SseFrame("3", "space.interaction",
                        "{\"spaceId\":\"s1\",\"channelId\":\"c1\",\"messageId\":\"m1\",\"userId\":\"u1\",\"customId\":\"sel:role\",\"componentType\":\"select\",\"values\":[\"r1\"]}"));
            }
        }

        assertEquals(2, buttons.size());
        assertEquals("btn:ok", buttons.get(0).customId());
        assertEquals("btn:legacy", buttons.get(1).customId());
        assertEquals(1, selects.size());
        assertEquals("sel:role", selects.getFirst().customId());
        assertEquals(List.of("r1"), selects.getFirst().values());
    }
}
