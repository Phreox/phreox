package talk.phreox.bot.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import talk.phreox.bot.message.MessageCreate;
import talk.phreox.bot.message.MessageEdit;
import talk.phreox.bot.message.Modal;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Typed HTTP REST client for the Phreox service API with automatic retry/backoff on HTTP 429 and 5xx responses.
 */
public final class PhreoxRestClient {

    public static final String API_PREFIX = "/api/v1";

    private static final Logger LOGGER = LoggerFactory.getLogger(PhreoxRestClient.class);
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(20);
    private static final int DEFAULT_MAX_RETRIES = 3;
    private static final long BASE_RETRY_MS = 350L;

    private final URI serviceUri;
    private final String token;
    private final HttpClient http;
    private final ObjectMapper mapper;
    private final int maxRetries;
    private final long baseRetryMs;

    public PhreoxRestClient(URI serviceUri, String token) {
        this(serviceUri, token, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(), new ObjectMapper(), DEFAULT_MAX_RETRIES, BASE_RETRY_MS);
    }

    public PhreoxRestClient(URI serviceUri, String token, HttpClient http, ObjectMapper mapper, int maxRetries, long baseRetryMs) {
        if (serviceUri == null) {
            throw new IllegalArgumentException("Service URI must not be null");
        }
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Bot token must not be blank");
        }

        this.serviceUri = URI.create(serviceUri.toString().replaceAll("/+$", ""));
        this.token = token.strip();
        this.http = http;
        this.mapper = mapper;
        this.maxRetries = Math.max(0, maxRetries);
        this.baseRetryMs = Math.max(10L, baseRetryMs);
    }

    public URI serviceUri() {
        return serviceUri;
    }

    public ObjectMapper mapper() {
        return mapper;
    }

    // ---- Auth & Self -------------------------------------------------------------------------------------------------

    public JsonNode me() {
        return getJson("/admin/me");
    }

    public void updateProfile(String profileJson) {
        var body = mapper.createObjectNode().put("profile", profileJson == null ? "{}" : profileJson);
        sendNoContent("PUT", "/profiles/me", body.toString());
    }

    public void setPresence(String status, String activityName) {
        var presenceBody = mapper.createObjectNode().put("status", status == null ? "ONLINE" : status);
        sendNoContent("PUT", "/presence", presenceBody.toString());

        if (activityName == null) {
            return;
        }

        var activityBody = mapper.createObjectNode();
        if (activityName.isBlank()) {
            activityBody.putNull("activity");
        }
        if (!activityName.isBlank()) {
            var activity = activityBody.putObject("activity");
            activity.put("key", "bot");
            activity.put("name", activityName);
            activity.put("startedAt", System.currentTimeMillis());
        }
        sendNoContent("PUT", "/presence/activity", activityBody.toString());
    }

    public JsonNode getProfile(String accountId) {
        return getJson("/profiles/" + encode(accountId));
    }

    // ---- Spaces & Stats ----------------------------------------------------------------------------------------------

    public JsonNode listSpaces() {
        return getJson("/spaces");
    }

    public JsonNode getSpace(String spaceId) {
        return getJson("/spaces/" + encode(spaceId));
    }

    public JsonNode spaceStats(String spaceId, int days) {
        var safeDays = Math.max(1, days);
        return getJson("/spaces/" + encode(spaceId) + "/stats?days=" + safeDays);
    }

    public JsonNode searchMessages(String spaceId, String query, String channelId, String authorId, int limit) {
        var params = new ArrayList<String>();
        if (query != null && !query.isBlank()) {
            params.add("q=" + encode(query));
        }
        if (channelId != null && !channelId.isBlank()) {
            params.add("channelId=" + encode(channelId));
        }
        if (authorId != null && !authorId.isBlank()) {
            params.add("authorId=" + encode(authorId));
        }
        if (limit > 0) {
            params.add("limit=" + limit);
        }

        var suffix = params.isEmpty() ? "" : "?" + String.join("&", params);
        return getJson("/spaces/" + encode(spaceId) + "/search" + suffix);
    }

    public JsonNode auditLog(String spaceId) {
        return getJson("/spaces/" + encode(spaceId) + "/audit");
    }

    public JsonNode voltState(String spaceId) {
        return getJson("/volt/spaces/" + encode(spaceId));
    }

    // ---- Messages ----------------------------------------------------------------------------------------------------

    public JsonNode sendMessage(String spaceId, String channelId, String content) {
        return sendMessage(spaceId, channelId, MessageCreate.of(content));
    }

    public JsonNode sendMessage(String spaceId, String channelId, MessageCreate message) {
        var path = "/spaces/" + encode(spaceId) + "/channels/" + encode(channelId) + "/messages";
        return sendJson("POST", path, message.toJson(mapper).toString());
    }

    public JsonNode editMessage(String spaceId, String channelId, String messageId, MessageEdit edit) {
        var path = "/spaces/" + encode(spaceId) + "/channels/" + encode(channelId) + "/messages/" + encode(messageId);
        return sendJson("PUT", path, edit.toJson(mapper).toString());
    }

    public void deleteMessage(String spaceId, String channelId, String messageId) {
        var path = "/spaces/" + encode(spaceId) + "/channels/" + encode(channelId) + "/messages/" + encode(messageId);
        sendNoContent("DELETE", path, null);
    }

    public void bulkDelete(String spaceId, String channelId, List<String> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return;
        }

        var body = mapper.createObjectNode();
        var array = body.putArray("messageIds");
        for (var id : messageIds) {
            array.add(id);
        }

        var path = "/spaces/" + encode(spaceId) + "/channels/" + encode(channelId) + "/messages/bulk-delete";
        try {
            sendNoContent("POST", path, body.toString());
        } catch (PhreoxApiException exception) {
            if (exception.statusCode() != 404 && exception.statusCode() != 405) {
                throw exception;
            }
            for (var id : messageIds) {
                deleteMessage(spaceId, channelId, id);
            }
        }
    }

    public JsonNode addReaction(String spaceId, String channelId, String messageId, String emoji) {
        var path = "/spaces/" + encode(spaceId) + "/channels/" + encode(channelId) + "/messages/" + encode(messageId) + "/reactions/" + encode(emoji);
        return sendJson("PUT", path, null);
    }

    public JsonNode removeReaction(String spaceId, String channelId, String messageId, String emoji) {
        var path = "/spaces/" + encode(spaceId) + "/channels/" + encode(channelId) + "/messages/" + encode(messageId) + "/reactions/" + encode(emoji);
        return sendJson("DELETE", path, null);
    }

    public void pinMessage(String spaceId, String channelId, String messageId) {
        var path = "/spaces/" + encode(spaceId) + "/channels/" + encode(channelId) + "/pins/" + encode(messageId);
        sendNoContent("PUT", path, null);
    }

    public void unpinMessage(String spaceId, String channelId, String messageId) {
        var path = "/spaces/" + encode(spaceId) + "/channels/" + encode(channelId) + "/pins/" + encode(messageId);
        sendNoContent("DELETE", path, null);
    }

    public void suppressEmbeds(String spaceId, String channelId, String messageId, boolean suppress) {
        var path = "/spaces/" + encode(spaceId) + "/channels/" + encode(channelId) + "/messages/" + encode(messageId) + "/embeds";
        var body = mapper.createObjectNode().put("suppressed", suppress).toString();
        sendNoContent("PATCH", path, body);
    }

    public JsonNode getMessages(String spaceId, String channelId, int limit) {
        return getMessages(spaceId, channelId, null, limit);
    }

    public JsonNode getMessages(String spaceId, String channelId, Long before, int limit) {
        var safeLimit = Math.max(1, limit);
        var query = before == null ? "?limit=" + safeLimit : "?before=" + before + "&limit=" + safeLimit;
        return getJson("/spaces/" + encode(spaceId) + "/channels/" + encode(channelId) + "/messages" + query);
    }

    // ---- Moderation & Roles ------------------------------------------------------------------------------------------

    public void kickMember(String spaceId, String userId, String reason) {
        var query = reason == null || reason.isBlank() ? "" : "?reason=" + encode(reason);
        sendNoContent("DELETE", "/spaces/" + encode(spaceId) + "/members/" + encode(userId) + query, null);
    }

    public void banMember(String spaceId, String userId, String reason, int deleteMessageDays) {
        var body = mapper.createObjectNode();
        if (reason != null && !reason.isBlank()) {
            body.put("reason", reason);
        }
        if (deleteMessageDays > 0) {
            body.put("deleteMessageDays", deleteMessageDays);
        }
        sendNoContent("POST", "/spaces/" + encode(spaceId) + "/members/" + encode(userId) + "/ban", body.toString());
    }

    public void unbanMember(String spaceId, String userId) {
        sendNoContent("DELETE", "/spaces/" + encode(spaceId) + "/members/" + encode(userId) + "/ban", null);
    }

    public void timeoutMember(String spaceId, String userId, Duration duration, String reason) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException("Timeout duration must be positive");
        }

        var body = mapper.createObjectNode();
        body.put("durationSeconds", duration.toSeconds());
        body.put("until", System.currentTimeMillis() + duration.toMillis());
        if (reason != null && !reason.isBlank()) {
            body.put("reason", reason);
        }
        sendNoContent("POST", "/spaces/" + encode(spaceId) + "/members/" + encode(userId) + "/timeout", body.toString());
    }

    public void assignRole(String spaceId, String userId, String roleId, Duration ttlOrNull) {
        var path = "/spaces/" + encode(spaceId) + "/members/" + encode(userId) + "/roles/" + encode(roleId);
        if (ttlOrNull == null) {
            sendNoContent("PUT", path, "{}");
            return;
        }

        var body = mapper.createObjectNode();
        body.put("ttlSeconds", ttlOrNull.toSeconds());
        body.put("expiresAt", System.currentTimeMillis() + ttlOrNull.toMillis());
        sendNoContent("PUT", path, body.toString());
    }

    public void removeRole(String spaceId, String userId, String roleId) {
        var path = "/spaces/" + encode(spaceId) + "/members/" + encode(userId) + "/roles/" + encode(roleId);
        sendNoContent("DELETE", path, null);
    }

    public JsonNode setMemberRoles(String spaceId, String userId, List<String> roleIds) {
        var body = mapper.createObjectNode();
        var arr = body.putArray("roleIds");
        if (roleIds != null) {
            roleIds.forEach(arr::add);
        }
        return sendJson("PUT", "/spaces/" + encode(spaceId) + "/members/" + encode(userId) + "/roles", body.toString());
    }

    /**
     * Moves a member currently connected to voice in {@code spaceId} to {@code targetChannelId},
     * or disconnects them from voice when {@code targetChannelId} is null or blank.
     */
    public JsonNode moveVoiceMember(String spaceId, String userId, String targetChannelId) {
        var body = mapper.createObjectNode();
        if (targetChannelId == null || targetChannelId.isBlank()) {
            body.putNull("targetChannelId");
        } else {
            body.put("targetChannelId", targetChannelId.strip());
        }
        return sendJson("POST", "/spaces/" + encode(spaceId) + "/members/" + encode(userId) + "/voice/move", body.toString());
    }

    /** Disconnects a member from their current voice channel in {@code spaceId}. */
    public JsonNode disconnectVoiceMember(String spaceId, String userId) {
        return moveVoiceMember(spaceId, userId, null);
    }

    // ---- Modals, Notices & Space Customization ----------------------------------------------------------------------

    public JsonNode openModal(String spaceId, String channelId, String userId, Modal modal) {
        return openModal(spaceId, channelId, userId, null, modal);
    }

    public JsonNode openModal(String spaceId, String channelId, String userId, String interactionId, Modal modal) {
        if (modal == null) {
            throw new IllegalArgumentException("Modal must not be null");
        }
        var body = mapper.createObjectNode();
        body.put("userId", userId);
        if (channelId != null && !channelId.isBlank()) {
            body.put("channelId", channelId);
        }
        if (interactionId != null && !interactionId.isBlank()) {
            body.put("interactionId", interactionId);
        }
        body.set("modal", modal.toJson(mapper));
        return sendJson("POST", "/spaces/" + encode(spaceId) + "/modals", body.toString());
    }

    public JsonNode sendNotice(String spaceId, String userId, String message) {
        return sendNotice(spaceId, userId, null, message, "info", null);
    }

    public JsonNode sendNotice(String spaceId, String userId, String title, String message, String tone, String icon) {
        var body = mapper.createObjectNode();
        body.put("userId", userId);
        body.put("message", message);
        if (title != null && !title.isBlank()) {
            body.put("title", title);
        }
        if (tone != null && !tone.isBlank()) {
            body.put("tone", tone);
        }
        if (icon != null && !icon.isBlank()) {
            body.put("icon", icon);
        }
        return sendJson("POST", "/spaces/" + encode(spaceId) + "/notices", body.toString());
    }

    public JsonNode updateOnboardingConfig(String spaceId, JsonNode configBody) {
        return sendJson("PUT", "/spaces/" + encode(spaceId) + "/onboarding/config", configBody == null ? "{}" : configBody.toString());
    }

    public JsonNode applyJoinRoles(String spaceId) {
        return sendJson("POST", "/spaces/" + encode(spaceId) + "/join-roles/apply", "{}");
    }

    public JsonNode updateChannel(String spaceId, String channelId, JsonNode patchBody) {
        return sendJson("PATCH", "/spaces/" + encode(spaceId) + "/channels/" + encode(channelId), patchBody == null ? "{}" : patchBody.toString());
    }

    // ---- Channels & Invites ------------------------------------------------------------------------------------------

    public JsonNode createChannel(
            String spaceId,
            String name,
            String type,
            String categoryId,
            boolean temporary,
            boolean privateChannel,
            List<String> allowedUsers
    ) {
        var body = mapper.createObjectNode();
        body.put("name", name);
        body.put("type", type == null || type.isBlank() ? "text" : type);
        if (categoryId != null && !categoryId.isBlank()) {
            body.put("categoryId", categoryId);
        }
        if (temporary) {
            body.put("temporary", true);
        }
        if (privateChannel) {
            body.put("private", true);
        }
        if (allowedUsers != null && !allowedUsers.isEmpty()) {
            var users = body.putArray("allowedUsers");
            for (var userId : allowedUsers) {
                users.add(userId);
            }
        }
        return sendJson("POST", "/spaces/" + encode(spaceId) + "/channels", body.toString());
    }

    public void deleteChannel(String spaceId, String channelId) {
        sendNoContent("DELETE", "/spaces/" + encode(spaceId) + "/channels/" + encode(channelId), null);
    }

    public JsonNode createInvite(String spaceId, int maxUses, String vanityOrNull) {
        var body = mapper.createObjectNode();
        if (maxUses > 0) {
            body.put("maxUses", maxUses);
        }
        if (vanityOrNull != null && !vanityOrNull.isBlank()) {
            body.put("vanity", vanityOrNull);
        }
        return sendJson("POST", "/spaces/" + encode(spaceId) + "/invites", body.toString());
    }

    // ---- Commands, Health, News & Releases ---------------------------------------------------------------------------

    public void registerCommands(String spaceId, List<CommandDefinition> commands) {
        var body = mapper.createObjectNode();
        var array = body.putArray("commands");
        if (commands != null) {
            for (var command : commands) {
                array.add(command.toJson(mapper));
            }
        }
        sendNoContent("PUT", "/spaces/" + encode(spaceId) + "/commands", body.toString());
    }

    public JsonNode clusterHealth() {
        var health = getJson("/health");
        var combined = mapper.createObjectNode();
        combined.set("health", health);

        try {
            combined.set("cluster", getJson("/admin/cluster"));
        } catch (PhreoxApiException ignored) {
            // Bots without super-admin access still receive service health details.
        }

        return combined;
    }

    public JsonNode listNews() {
        return getJson("/news");
    }

    public JsonNode latestRelease() {
        return latestRelease("release");
    }

    public JsonNode latestRelease(String channel) {
        var safeChannel = channel == null || channel.isBlank() ? "release" : channel.strip();
        return getJson("/update/0.0.0?channel=" + encode(safeChannel) + "&os=linux&arch=x86_64");
    }

    // ---- Low-level HTTP transport with retry/backoff -----------------------------------------------------------------

    public JsonNode getJson(String path) {
        return sendJson("GET", path, null);
    }

    public JsonNode sendJson(String method, String path, String body) {
        var response = execute(method, path, body);
        var text = response.body();
        if (text == null || text.isBlank()) {
            return mapper.createObjectNode();
        }
        return mapper.readTree(text);
    }

    public void sendNoContent(String method, String path, String body) {
        execute(method, path, body);
    }

    private HttpResponse<String> execute(String method, String path, String body) {
        var request = buildRequest(method, path, body);

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            try {
                var response = http.send(request, HttpResponse.BodyHandlers.ofString());
                var status = response.statusCode();

                if (status >= 200 && status < 300) {
                    return response;
                }

                if (!isRetryable(status) || attempt == maxRetries) {
                    throw new PhreoxApiException(status, path, response.body());
                }

                var delayMs = retryDelayMs(response, attempt);
                LOGGER.debug("Retrying {} {} after HTTP {} in {}ms (attempt {}/{})", method, path, status, delayMs, attempt + 1, maxRetries);
                sleep(delayMs, path);
            } catch (IOException exception) {
                if (attempt == maxRetries) {
                    throw new PhreoxApiException(path, exception);
                }
                var delayMs = backoffMs(attempt);
                LOGGER.debug("Retrying {} {} after I/O failure in {}ms: {}", method, path, delayMs, exception.getMessage());
                sleep(delayMs, path);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new PhreoxApiException(path, exception);
            }
        }

        throw new PhreoxApiException(0, path, "Retries exhausted");
    }

    private HttpRequest buildRequest(String method, String path, String body) {
        var builder = HttpRequest.newBuilder(serviceUri.resolve(API_PREFIX + path))
                .timeout(DEFAULT_TIMEOUT)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json");

        if (body == null) {
            return builder.method(method, HttpRequest.BodyPublishers.noBody()).build();
        }

        return builder.header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body))
                .build();
    }

    private static boolean isRetryable(int status) {
        return status == 429 || (status >= 500 && status < 600);
    }

    private long retryDelayMs(HttpResponse<String> response, int attempt) {
        var retryAfter = response.headers().firstValue("Retry-After");
        if (retryAfter.isPresent()) {
            try {
                return Math.max(50L, Long.parseLong(retryAfter.get().strip()) * 1000L);
            } catch (NumberFormatException ignored) {
                // Fall back to exponential backoff when Retry-After is not numeric seconds.
            }
        }
        return backoffMs(attempt);
    }

    private long backoffMs(int attempt) {
        return baseRetryMs << Math.min(attempt, 6);
    }

    private static void sleep(long millis, String path) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new PhreoxApiException(path, exception);
        }
    }

    public static String encode(String value) {
        if (value == null) {
            return "";
        }
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
