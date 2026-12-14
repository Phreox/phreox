package talk.phreox.migrator.discord;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import java.util.Set;

/** Downloads a Discord guild icon and encodes it as a Phreox-compatible data URL within the 700 KB limit. */
public final class IconDownloader {

    /** Matches SpaceService.MAX_PICTURE (700,000 characters for the full data URL). */
    public static final int MAX_DATA_URL_CHARS = 700_000;

    private static final Logger LOGGER = LoggerFactory.getLogger(IconDownloader.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    private static final Set<String> SUPPORTED_MIME_TYPES = Set.of(
            "image/png",
            "image/jpeg",
            "image/webp",
            "image/gif"
    );

    public String downloadAsDataUrl(String iconUrl) {
        if (iconUrl == null || iconUrl.isBlank()) {
            return null;
        }

        try (var client = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build()) {
            var request = HttpRequest.newBuilder(URI.create(iconUrl))
                    .timeout(TIMEOUT)
                    .GET()
                    .build();

            var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());

            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                LOGGER.warn("Skipping guild icon: HTTP {} from {}", response.statusCode(), iconUrl);
                return null;
            }

            var mimeType = resolveMimeType(response.headers().firstValue("Content-Type").orElse(""), iconUrl);

            if (mimeType == null) {
                LOGGER.warn("Skipping guild icon: unsupported image content type for {}", iconUrl);
                return null;
            }

            var dataUrl = "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(response.body());

            if (dataUrl.length() > MAX_DATA_URL_CHARS) {
                LOGGER.warn("Skipping guild icon: encoded size {} exceeds Phreox limit {}", dataUrl.length(), MAX_DATA_URL_CHARS);
                return null;
            }

            return dataUrl;
        } catch (IOException | InterruptedException | IllegalArgumentException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }

            LOGGER.warn("Skipping guild icon due to download error: {}", exception.getMessage());
            return null;
        }
    }

    private String resolveMimeType(String contentTypeHeader, String iconUrl) {
        var normalized = contentTypeHeader.split(";")[0].trim().toLowerCase();

        if ("image/jpg".equals(normalized)) {
            return "image/jpeg";
        }

        if (SUPPORTED_MIME_TYPES.contains(normalized)) {
            return normalized;
        }

        var lowerUrl = iconUrl.toLowerCase();

        if (lowerUrl.contains(".gif")) {
            return "image/gif";
        }

        if (lowerUrl.contains(".webp")) {
            return "image/webp";
        }

        if (lowerUrl.contains(".jpg") || lowerUrl.contains(".jpeg")) {
            return "image/jpeg";
        }

        if (lowerUrl.contains(".png")) {
            return "image/png";
        }

        return null;
    }
}
