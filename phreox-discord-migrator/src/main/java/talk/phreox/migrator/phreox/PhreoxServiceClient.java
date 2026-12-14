package talk.phreox.migrator.phreox;

import talk.phreox.migrator.model.SpaceDoc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;

/** HTTP client for the phreox-service REST API ({@code /api/v1}). */
public final class PhreoxServiceClient implements AutoCloseable {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final String baseUrl;
    private final HttpClient httpClient;
    private final ObjectMapper mapper;

    public record SessionInfo(String token, String accountId, String username) {
    }

    public record AccountInfo(String id, String username) {
    }

    public record SpaceResult(String id, String ownerId, long version) {
    }

    public PhreoxServiceClient(String baseUrl, ObjectMapper mapper) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("Phreox service URL is required");
        }

        this.baseUrl = stripTrailingSlash(baseUrl.trim());
        this.mapper = mapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .build();
    }

    public SessionInfo login(String username, String password, String code) throws IOException, InterruptedException {
        var payload = new LinkedHashMap<String, Object>();
        payload.put("username", username);
        payload.put("password", password);

        if (code != null && !code.isBlank()) {
            payload.put("code", code);
        }

        var response = sendJson("POST", "/api/v1/auth/login", null, payload);

        return new SessionInfo(
                response.path("token").asString(""),
                response.path("accountId").asString(""),
                response.path("username").asString("")
        );
    }

    public AccountInfo me(String token) throws IOException, InterruptedException {
        var response = sendJson("GET", "/api/v1/auth/me", token, null);

        return new AccountInfo(
                response.path("id").asString(""),
                response.path("username").asString("")
        );
    }

    public SpaceResult createSpace(String token, SpaceDoc document) throws IOException, InterruptedException {
        var response = sendJson("POST", "/api/v1/spaces", token, document);

        return toSpaceResult(response);
    }

    public SpaceResult getSpace(String token, String spaceId) throws IOException, InterruptedException {
        var response = sendJson("GET", "/api/v1/spaces/" + spaceId, token, null);

        return toSpaceResult(response);
    }

    public SpaceResult updateSpace(String token, String spaceId, SpaceDoc document, long baseVersion)
            throws IOException, InterruptedException {
        var payload = new LinkedHashMap<String, Object>();
        payload.put("state", document);
        payload.put("baseVersion", baseVersion);

        var response = sendJson("PUT", "/api/v1/spaces/" + spaceId, token, payload);

        return toSpaceResult(response);
    }

    @Override
    public void close() {
        httpClient.close();
    }

    private JsonNode sendJson(String method, String path, String token, Object body)
            throws IOException, InterruptedException {
        var builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(TIMEOUT)
                .header("Accept", "application/json");

        if (token != null && !token.isBlank()) {
            builder.header("Authorization", "Bearer " + token);
        }

        if (body != null) {
            var json = mapper.writeValueAsString(body);
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(json));
        }

        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }

        var response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException(
                    "Phreox API " + method + " " + path + " failed with HTTP " + response.statusCode() + ": " + response.body()
            );
        }

        return mapper.readTree(response.body());
    }

    private SpaceResult toSpaceResult(JsonNode node) {
        return new SpaceResult(
                node.path("id").asString(""),
                node.path("ownerId").asString(""),
                node.path("version").asLong(0)
        );
    }

    private static String stripTrailingSlash(String url) {
        var result = url;

        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }

        return result;
    }
}
