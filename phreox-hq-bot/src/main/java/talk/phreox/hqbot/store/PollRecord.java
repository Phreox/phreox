package talk.phreox.hqbot.store;

import talk.phreox.bot.message.ActionRow;
import talk.phreox.bot.message.Button;
import talk.phreox.bot.message.Component;
import talk.phreox.bot.message.Embed;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Persisted interactive community poll with live vote counts and Unicode progress bar rendering.
 */
public record PollRecord(
        String id,
        String spaceId,
        String channelId,
        String messageId,
        String question,
        List<String> options,
        Map<String, Integer> votes,
        Instant createdAt
) {

    public static final int BAR_WIDTH = 12;

    public PollRecord {
        options = options == null ? List.of() : List.copyOf(options);
        votes = votes == null ? Map.of() : Map.copyOf(votes);
    }

    public int countFor(int optionIndex) {
        var count = 0;
        for (var choice : votes.values()) {
            if (choice != null && choice == optionIndex) {
                count++;
            }
        }
        return count;
    }

    public int totalVotes() {
        return votes.size();
    }

    public Embed toEmbed() {
        var total = totalVotes();
        var builder = Embed.builder()
                .title("📊 " + question)
                .color(Embed.COLOR_EMBER)
                .footer("Poll ID: " + id + " • Total votes: " + total)
                .timestamp(createdAt == null ? Instant.now() : createdAt);

        var lines = new StringBuilder();
        for (int index = 0; index < options.size(); index++) {
            var count = countFor(index);
            var percent = total == 0 ? 0 : Math.round((count * 100.0f) / total);
            var bar = renderProgressBar(count, total, BAR_WIDTH);

            if (!lines.isEmpty()) {
                lines.append('\n');
            }
            lines.append("**").append(index + 1).append(". ").append(options.get(index)).append("**\n");
            lines.append('`').append(bar).append("` **").append(percent).append("%** (").append(count).append(count == 1 ? " vote)" : " votes)");
        }

        return builder.description(lines.toString()).build();
    }

    public ActionRow toActionRow() {
        var buttons = new ArrayList<Component>();
        var limit = Math.min(options.size(), ActionRow.MAX_BUTTONS);
        for (int index = 0; index < limit; index++) {
            var label = (index + 1) + ". " + truncate(options.get(index), 24);
            buttons.add(Button.secondary("ignis:poll:" + id + ":" + index, label));
        }
        return ActionRow.of(buttons);
    }

    public static String renderProgressBar(int votes, int totalVotes, int width) {
        var safeWidth = Math.max(4, width);
        if (totalVotes <= 0 || votes <= 0) {
            return "░".repeat(safeWidth);
        }

        var filled = (int) Math.round(((double) votes / totalVotes) * safeWidth);
        filled = Math.max(0, Math.min(safeWidth, filled));
        return "█".repeat(filled) + "░".repeat(safeWidth - filled);
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        if (text.length() <= max) {
            return text;
        }
        return text.substring(0, max - 1) + "…";
    }
}
