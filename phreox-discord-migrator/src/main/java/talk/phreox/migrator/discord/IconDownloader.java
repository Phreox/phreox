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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Downloads a Discord guild icon or custom emojis and encodes them as Phreox-compatible data URLs. */
public final class IconDownloader {

    /** Matches SpaceService.MAX_PICTURE (700,000 characters for the full data URL). */
    public static final int MAX_DATA_URL_CHARS = 700_000;
    public static final int MAX_EMOJI_DATA_URL_CHARS = 128_000;
    public static final int MAX_TOTAL_EMOJI_DATA_URL_CHARS = 1_000_000;

    private static final Logger LOGGER = LoggerFactory.getLogger(IconDownloader.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    private static final Set<String> SUPPORTED_MIME_TYPES = Set.of(
            "image/png",
            "image/jpeg",
            "image/webp",
            "image/gif"
    );

    public String downloadAsDataUrl(String iconUrl) {
        return downloadAsDataUrl(iconUrl, MAX_DATA_URL_CHARS);
    }

    public String downloadAsDataUrl(String imageUrl, int maxChars) {
        if (imageUrl == null || imageUrl.isBlank()) {
            return null;
        }

        try (var client = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build()) {
            return fetchOne(client, imageUrl, maxChars);
        }
    }

    public Map<String, String> downloadEmojis(List<DiscordEmoji> emojis) {
        if (emojis == null || emojis.isEmpty()) {
            return Map.of();
        }

        var result = new LinkedHashMap<String, String>();
        var totalChars = 0;

        try (var client = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build()) {
            for (var emoji : emojis) {
                if (emoji == null || emoji.id() == null || emoji.imageUrl() == null || emoji.imageUrl().isBlank()) {
                    continue;
                }

                if (emoji.imageUrl().startsWith("data:")) {
                    if (emoji.imageUrl().length() <= MAX_EMOJI_DATA_URL_CHARS && totalChars + emoji.imageUrl().length() <= MAX_TOTAL_EMOJI_DATA_URL_CHARS) {
                        result.put(emoji.id(), emoji.imageUrl());
                        totalChars += emoji.imageUrl().length();
                    }
                    continue;
                }

                var fetchUrl = compactDiscordEmojiUrl(emoji.imageUrl());
                var dataUrl = fetchOne(client, fetchUrl, MAX_EMOJI_DATA_URL_CHARS);

                if (dataUrl == null) {
                    continue;
                }

                if (totalChars + dataUrl.length() > MAX_TOTAL_EMOJI_DATA_URL_CHARS) {
                    LOGGER.warn("Reached total custom emoji size budget ({} chars); skipping remaining emojis", MAX_TOTAL_EMOJI_DATA_URL_CHARS);
                    break;
                }

                result.put(emoji.id(), dataUrl);
                totalChars += dataUrl.length();
            }
        }

        return Map.copyOf(result);
    }

    private String fetchOne(HttpClient client, String imageUrl, int maxChars) {
        try {
            var request = HttpRequest.newBuilder(URI.create(imageUrl))
                    .timeout(TIMEOUT)
                    .GET()
                    .build();

            var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());

            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                LOGGER.warn("Skipping image: HTTP {} from {}", response.statusCode(), imageUrl);
                return null;
            }

            var mimeType = resolveMimeType(response.headers().firstValue("Content-Type").orElse(""), imageUrl);

            if (mimeType == null) {
                LOGGER.warn("Skipping image: unsupported content type for {}", imageUrl);
                return null;
            }

            var dataUrl = "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(response.body());

            if (dataUrl.length() > maxChars) {
                LOGGER.warn("Skipping image: encoded size {} exceeds limit {}", dataUrl.length(), maxChars);
                return null;
            }

            return dataUrl;
        } catch (IOException | InterruptedException | IllegalArgumentException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }

            LOGGER.warn("Skipping image due to download error: {}", exception.getMessage());
            return null;
        }
    }

    private static String compactDiscordEmojiUrl(String url) {
        if (url.contains("cdn.discordapp.com") && !url.contains("?")) {
            return url + "?size=64";
        }

        return url;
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
