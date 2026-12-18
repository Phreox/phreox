package talk.phreox.bot.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import talk.phreox.bot.event.ButtonClickEvent;
import talk.phreox.bot.event.CommandEvent;
import talk.phreox.bot.event.EventBus;
import talk.phreox.bot.event.MemberJoinEvent;
import talk.phreox.bot.event.MemberLeaveEvent;
import talk.phreox.bot.event.MessageCreateEvent;
import talk.phreox.bot.event.MessageDeleteEvent;
import talk.phreox.bot.event.MessageEditEvent;
import talk.phreox.bot.event.ModalSubmitEvent;
import talk.phreox.bot.event.NewsEvent;
import talk.phreox.bot.event.PresenceEvent;
import talk.phreox.bot.event.ReadyEvent;
import talk.phreox.bot.event.SelectMenuEvent;
import talk.phreox.bot.event.SpaceUpdateEvent;
import talk.phreox.bot.event.VoiceStateEvent;
import talk.phreox.bot.event.VoltEvent;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Resilient Server-Sent Events gateway client with exponential backoff reconnect, {@code Last-Event-ID} resume,
 * per-channel message sequence deduplication, and virtual-thread event dispatch through {@link EventBus}.
 */
public final class GatewayClient implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(GatewayClient.class);
    private static final int MESSAGE_PAGE_SIZE = 30;
    private static final Duration INITIAL_BACKOFF = Duration.ofSeconds(1);
    private static final Duration MAX_BACKOFF = Duration.ofSeconds(30);

    private final PhreoxRestClient rest;
    private final EventBus eventBus;
    private final String token;
    private final HttpClient http;
    private final ObjectMapper mapper;
    private final Consumer<Exception> errorHandler;
    private final Map<String, Long> lastSeq = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> knownMembers = new ConcurrentHashMap<>();
    private final long startedAt = System.currentTimeMillis();

    private volatile String selfId = "";
    private volatile String lastEventId = "";
    private volatile boolean running;
    private volatile Thread runner;

    public GatewayClient(PhreoxRestClient rest, EventBus eventBus, String token, Consumer<Exception> errorHandler) {
        this.rest = rest;
        this.eventBus = eventBus;
        this.token = token.strip();
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        this.mapper = rest.mapper();
        this.errorHandler = errorHandler == null
                ? exception -> LOGGER.warn("Gateway error: {}", exception.getMessage())
                : errorHandler;
    }

    public String selfId() {
        return selfId;
    }

    public String lastEventId() {
        return lastEventId;
    }

    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        runner = Thread.ofPlatform().name("phreox-gateway").daemon(false).start(this::loop);
    }

    public void join() throws InterruptedException {
        var current = runner;
        if (current != null) {
            current.join();
        }
    }

    @Override
    public void close() {
        running = false;
        var current = runner;
        if (current != null) {
            current.interrupt();
        }
    }

    /** Processes a single decoded SSE frame; exposed package-publicly for unit testing. */
    public void handleFrame(SseParser.SseFrame frame) {
        if (frame == null) {
            return;
        }
        if (frame.id() != null && !frame.id().isBlank()) {
            lastEventId = frame.id();
        }

        try {
            var payload = parsePayload(frame.data());
            switch (frame.event()) {
                case "ready" -> eventBus.publish(new ReadyEvent(selfId, Instant.now()));
                case "space.message" -> handleSpaceMessage(payload);
                case "space.changed" -> handleSpaceChanged(payload);
                case "space.voice" -> handleSpaceVoice(payload);
                case "space.interaction" -> handleInteraction(payload);
                case "bot.modal.submit" -> handleModalSubmit(payload);
                case "bot.command" -> handleCommand(payload);
                case "volt.changed" -> eventBus.publish(new VoltEvent(payload.path("spaceId").asString(""), payload));
                case "presence.changed" -> handlePresence(payload);
                case "news.changed" -> handleNews(payload);
                default -> LOGGER.debug("Ignoring unhandled gateway event '{}'", frame.event());
            }
        } catch (RuntimeException exception) {
            errorHandler.accept(exception);
        }
    }

    private void loop() {
        var pause = INITIAL_BACKOFF;

        while (running) {
            try {
                identify();
                stream();
                pause = INITIAL_BACKOFF;
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return;
            } catch (IOException | RuntimeException exception) {
                if (!running) {
                    return;
                }
                errorHandler.accept(exception);
            }

            if (!running) {
                return;
            }

            if (!sleep(pause)) {
                return;
            }
            pause = nextBackoff(pause);
        }
    }

    private void identify() {
        var me = rest.me();
        selfId = me.path("id").asString("");
        seedKnownMembers();
    }

    private void seedKnownMembers() {
        try {
            var spaces = rest.listSpaces();
            if (!spaces.isArray()) {
                return;
            }
            for (var space : spaces) {
                var spaceId = space.path("id").asString("");
                if (spaceId.isEmpty()) {
                    continue;
                }
                knownMembers.put(spaceId, readStringSet(space.path("members")));
            }
        } catch (RuntimeException ignored) {
            // Optional warm-up for join/leave diffing; not all test mocks implement GET /spaces.
        }
    }

    private void stream() throws IOException, InterruptedException {
        var builder = HttpRequest.newBuilder(rest.serviceUri().resolve(PhreoxRestClient.API_PREFIX + "/events"))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "text/event-stream");

        var resumeId = lastEventId;
        if (resumeId != null && !resumeId.isBlank()) {
            builder.header("Last-Event-ID", resumeId);
        }

        var response = http.send(builder.GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            throw new IOException("The service answered HTTP " + response.statusCode() + " to the event stream");
        }

        var parser = new SseParser(this::handleFrame);
        try (var reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            while (running && (line = reader.readLine()) != null) {
                parser.feed(line);
            }
        }
    }

    private void handleSpaceMessage(JsonNode payload) {
        var spaceId = payload.path("spaceId").asString("");
        var channelId = payload.path("channelId").asString("");
        if (spaceId.isEmpty() || channelId.isEmpty()) {
            return;
        }

        var action = payload.path("action").asString("");
        if ("delete".equals(action) || "deleted".equals(action)) {
            eventBus.publish(new MessageDeleteEvent(spaceId, channelId, payload.path("messageId").asString("")));
            return;
        }
        if ("edit".equals(action) || "edited".equals(action)) {
            eventBus.publish(new MessageEditEvent(
                    spaceId,
                    channelId,
                    payload.path("messageId").asString(""),
                    payload.path("senderId").asString(""),
                    payload.path("content").asString(""),
                    payload.path("editedAt").asLong(System.currentTimeMillis()),
                    payload
            ));
            return;
        }

        loadNewMessages(spaceId, channelId);
    }

    private void loadNewMessages(String spaceId, String channelId) {
        var page = rest.getMessages(spaceId, channelId, MESSAGE_PAGE_SIZE);
        var key = spaceId + "/" + channelId;

        for (var message : page.path("messages")) {
            var seq = message.path("seq").asLong();
            if (seq <= lastSeq.getOrDefault(key, 0L)) {
                continue;
            }
            lastSeq.merge(key, seq, Math::max);

            var sender = message.path("senderId").asString("");
            var createdAt = message.path("createdAt").asLong();
            var systemKind = message.path("system").asString("");

            if (sender.equals(selfId) || createdAt < startedAt || !systemKind.isEmpty()) {
                continue;
            }

            eventBus.publish(new MessageCreateEvent(
                    spaceId,
                    channelId,
                    message.path("id").asString(""),
                    seq,
                    sender,
                    message.path("content").asString(""),
                    createdAt,
                    message
            ));
        }
    }

    private void handleSpaceChanged(JsonNode payload) {
        var spaceId = payload.path("spaceId").asString("");
        var removed = payload.path("removed").asBoolean(false);
        eventBus.publish(new SpaceUpdateEvent(spaceId, removed, payload));

        if (spaceId.isEmpty() || removed) {
            knownMembers.remove(spaceId);
            return;
        }

        var joinedNode = payload.path("joinedUserId");
        if (!joinedNode.asString("").isEmpty()) {
            var userId = joinedNode.asString("");
            knownMembers.computeIfAbsent(spaceId, ignored -> ConcurrentHashMap.newKeySet()).add(userId);
            eventBus.publish(new MemberJoinEvent(spaceId, userId, Instant.now()));
            return;
        }

        var leftNode = payload.path("leftUserId");
        if (!leftNode.asString("").isEmpty()) {
            var userId = leftNode.asString("");
            knownMembers.computeIfAbsent(spaceId, ignored -> ConcurrentHashMap.newKeySet()).remove(userId);
            eventBus.publish(new MemberLeaveEvent(spaceId, userId, Instant.now()));
            return;
        }

        diffSpaceMembers(spaceId);
    }

    private void diffSpaceMembers(String spaceId) {
        try {
            var space = rest.getSpace(spaceId);
            var current = readStringSet(space.path("members"));
            var previous = knownMembers.put(spaceId, current);
            if (previous == null) {
                return;
            }

            var now = Instant.now();
            for (var userId : current) {
                if (!previous.contains(userId)) {
                    eventBus.publish(new MemberJoinEvent(spaceId, userId, now));
                }
            }
            for (var userId : previous) {
                if (!current.contains(userId)) {
                    eventBus.publish(new MemberLeaveEvent(spaceId, userId, now));
                }
            }
        } catch (RuntimeException ignored) {
            // Space lookup can fail if bot was removed or space is inaccessible.
        }
    }

    private void handleSpaceVoice(JsonNode payload) {
        eventBus.publish(new VoiceStateEvent(
                payload.path("spaceId").asString(""),
                payload.path("channelId").asString(""),
                payload.path("userId").asString(""),
                payload
        ));
    }

    private void handleInteraction(JsonNode payload) {
        var interactionId = payload.path("id").asString(payload.path("interactionId").asString(""));
        var spaceId = payload.path("spaceId").asString("");
        var channelId = payload.path("channelId").asString("");
        var messageId = payload.path("messageId").asString("");
        var userId = payload.path("userId").asString(payload.path("actorId").asString(""));
        var customId = payload.path("customId").asString("");
        var componentType = payload.path("componentType").asString("");
        var valuesNode = payload.path("values");
        var hasValues = valuesNode.isArray() && !valuesNode.isEmpty();

        var isSelectType = componentType.toLowerCase(java.util.Locale.ROOT).endsWith("select");

        if (isSelectType || hasValues) {
            var values = new ArrayList<String>();
            if (valuesNode.isArray()) {
                for (var item : valuesNode) {
                    values.add(item.asString(""));
                }
            }
            eventBus.publish(new SelectMenuEvent(interactionId, spaceId, channelId, messageId, userId, customId, values, payload));
            return;
        }

        eventBus.publish(new ButtonClickEvent(interactionId, spaceId, channelId, messageId, userId, customId, payload));
    }

    private void handleModalSubmit(JsonNode payload) {
        eventBus.publish(new ModalSubmitEvent(
                payload.path("modalSessionId").asString(""),
                payload.path("interactionId").asString(""),
                payload.path("spaceId").asString(""),
                payload.path("channelId").asString(""),
                payload.path("userId").asString(""),
                payload.path("customId").asString(""),
                payload.path("values"),
                payload.path("resolved"),
                payload
        ));
    }

    private void handleCommand(JsonNode payload) {
        var interactionId = payload.path("id").asString(payload.path("interactionId").asString(""));
        var spaceId = payload.path("spaceId").asString("");
        var channelId = payload.path("channelId").asString("");
        var userId = payload.path("userId").asString(payload.path("actorId").asString(""));
        var commandName = payload.path("command").asString(payload.path("name").asString(""));
        var options = new LinkedHashMap<String, String>();

        var optionsNode = payload.path("options");
        if (optionsNode.isObject()) {
            optionsNode.properties().forEach(entry -> options.put(entry.getKey(), entry.getValue().asString("")));
        }

        eventBus.publish(new CommandEvent(interactionId, spaceId, channelId, userId, commandName, options, payload));
    }

    private void handlePresence(JsonNode payload) {
        eventBus.publish(new PresenceEvent(
                payload.path("accountId").asString(""),
                payload.path("status").asString(""),
                payload
        ));
    }

    private void handleNews(JsonNode payload) {
        eventBus.publish(new NewsEvent(
                payload.path("id").asString(""),
                payload.path("action").asString("updated"),
                payload
        ));
    }

    private JsonNode parsePayload(String rawData) {
        if (rawData == null || rawData.isBlank()) {
            return mapper.createObjectNode();
        }
        return mapper.readTree(rawData);
    }

    private static Set<String> readStringSet(JsonNode arrayNode) {
        var set = new HashSet<String>();
        if (arrayNode != null && arrayNode.isArray()) {
            for (var item : arrayNode) {
                var value = item.asString("");
                if (!value.isEmpty()) {
                    set.add(value);
                }
            }
        }
        return set;
    }

    private static Duration nextBackoff(Duration current) {
        var doubled = current.multipliedBy(2);
        return doubled.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : doubled;
    }

    private static boolean sleep(Duration pause) {
        try {
            Thread.sleep(pause);
            return true;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
