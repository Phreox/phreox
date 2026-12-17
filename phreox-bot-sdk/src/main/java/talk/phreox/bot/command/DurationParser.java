package talk.phreox.bot.command;

import java.time.Duration;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Parses compact human duration expressions such as {@code 30s}, {@code 15m}, {@code 2h}, {@code 7d}, {@code 1w}, or {@code 1h30m}.
 */
public final class DurationParser {

    private static final Pattern TOKEN = Pattern.compile("(\\d+)([smhdw])", Pattern.CASE_INSENSITIVE);

    private DurationParser() {
    }

    public static Optional<Duration> parse(String input) {
        if (input == null || input.isBlank()) {
            return Optional.empty();
        }

        var trimmed = input.strip();
        var matcher = TOKEN.matcher(trimmed);
        var totalSeconds = 0L;
        var matchedEnd = 0;

        while (matcher.find()) {
            if (matcher.start() != matchedEnd) {
                return Optional.empty();
            }

            var amount = Long.parseLong(matcher.group(1));
            var unit = matcher.group(2).toLowerCase();
            var multiplier = switch (unit) {
                case "s" -> 1L;
                case "m" -> 60L;
                case "h" -> 3600L;
                case "d" -> 86400L;
                case "w" -> 604800L;
                default -> 0L;
            };

            totalSeconds += Math.multiplyExact(amount, multiplier);
            matchedEnd = matcher.end();
        }

        if (matchedEnd == 0 || matchedEnd != trimmed.length() || totalSeconds <= 0) {
            return Optional.empty();
        }

        return Optional.of(Duration.ofSeconds(totalSeconds));
    }

    public static String format(Duration duration) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            return "0s";
        }

        var remaining = duration.toSeconds();
        if (remaining <= 0) {
            return "0s";
        }
        var parts = new StringBuilder();

        remaining = appendUnit(parts, remaining, 86400L, "d");
        remaining = appendUnit(parts, remaining, 3600L, "h");
        remaining = appendUnit(parts, remaining, 60L, "m");
        appendUnit(parts, remaining, 1L, "s");

        return parts.toString().strip();
    }

    private static long appendUnit(StringBuilder target, long seconds, long unitSeconds, String suffix) {
        var count = seconds / unitSeconds;
        if (count <= 0) {
            return seconds;
        }
        if (!target.isEmpty()) {
            target.append(' ');
        }
        target.append(count).append(suffix);
        return seconds % unitSeconds;
    }
}
