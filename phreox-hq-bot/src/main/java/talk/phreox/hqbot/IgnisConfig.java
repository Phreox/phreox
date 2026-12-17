package talk.phreox.hqbot;

import talk.phreox.bot.PhreoxBot;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Runtime configuration for Ignis loaded from environment variables and optional {@code --KEY=VALUE} CLI arguments.
 */
public record IgnisConfig(
        String token,
        String serviceUrl,
        String hqSpaceId,
        String welcomeChannelId,
        String logChannelId,
        String announcementsChannelId,
        String supportChannelId,
        String prefix,
        Path dataDir,
        Set<String> staffRoles
) {

    public static final String DEFAULT_PREFIX = "!";
    public static final String DEFAULT_DATA_DIR = "data";

    public IgnisConfig {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("PHREOX_BOT_TOKEN is required");
        }
        serviceUrl = serviceUrl == null || serviceUrl.isBlank() ? PhreoxBot.DEFAULT_SERVICE : serviceUrl.strip();
        hqSpaceId = normalize(hqSpaceId);
        welcomeChannelId = normalize(welcomeChannelId);
        logChannelId = normalize(logChannelId);
        announcementsChannelId = normalize(announcementsChannelId);
        supportChannelId = normalize(supportChannelId);
        prefix = prefix == null || prefix.isBlank() ? DEFAULT_PREFIX : prefix.strip();
        dataDir = dataDir == null ? Path.of(DEFAULT_DATA_DIR) : dataDir;
        staffRoles = staffRoles == null ? Set.of() : Set.copyOf(staffRoles);
    }

    public static IgnisConfig load(Map<String, String> env, String[] args) {
        var merged = new LinkedHashMap<String, String>();
        if (env != null) {
            merged.putAll(env);
        }

        if (args != null) {
            for (var arg : args) {
                parseCliArg(arg, merged);
            }
        }

        return new IgnisConfig(
                merged.getOrDefault("PHREOX_BOT_TOKEN", ""),
                merged.getOrDefault("PHREOX_SERVICE_URL", PhreoxBot.DEFAULT_SERVICE),
                merged.getOrDefault("PHREOX_HQ_SPACE_ID", ""),
                merged.getOrDefault("PHREOX_HQ_WELCOME_CHANNEL", ""),
                merged.getOrDefault("PHREOX_HQ_LOG_CHANNEL", ""),
                merged.getOrDefault("PHREOX_HQ_ANNOUNCEMENTS_CHANNEL", ""),
                merged.getOrDefault("PHREOX_HQ_SUPPORT_CHANNEL", ""),
                merged.getOrDefault("PHREOX_HQ_PREFIX", DEFAULT_PREFIX),
                Path.of(merged.getOrDefault("PHREOX_HQ_DATA_DIR", DEFAULT_DATA_DIR)),
                parseCsv(merged.getOrDefault("PHREOX_HQ_STAFF_ROLES", ""))
        );
    }

    private static void parseCliArg(String arg, Map<String, String> target) {
        if (arg == null || !arg.startsWith("--")) {
            return;
        }
        var equals = arg.indexOf('=');
        if (equals <= 2) {
            return;
        }
        var key = arg.substring(2, equals).strip().toUpperCase().replace('-', '_');
        var value = arg.substring(equals + 1).strip();
        target.put(key, value);
    }

    private static Set<String> parseCsv(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::strip)
                .filter(item -> !item.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    private static String normalize(String value) {
        return value == null ? "" : value.strip();
    }
}
