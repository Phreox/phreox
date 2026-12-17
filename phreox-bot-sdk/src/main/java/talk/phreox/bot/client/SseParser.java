package talk.phreox.bot.client;

import java.util.function.Consumer;

/**
 * Line-by-line Server-Sent Events parser supporting event name, multi-line data, and event IDs.
 */
public final class SseParser {

    public record SseFrame(String id, String event, String data) {
    }

    private final Consumer<SseFrame> listener;
    private String eventName = "message";
    private String eventId = "";
    private final StringBuilder data = new StringBuilder();

    public SseParser(Consumer<SseFrame> listener) {
        if (listener == null) {
            throw new IllegalArgumentException("SSE frame listener must not be null");
        }
        this.listener = listener;
    }

    public void feed(String line) {
        if (line == null) {
            return;
        }

        if (line.isEmpty()) {
            flush();
            return;
        }

        if (line.startsWith(":")) {
            return;
        }

        var colon = line.indexOf(':');
        var field = colon < 0 ? line : line.substring(0, colon);
        var value = colon < 0 ? "" : stripSingleLeadingSpace(line.substring(colon + 1));

        switch (field) {
            case "event" -> eventName = value;
            case "id" -> eventId = value;
            case "data" -> {
                if (!data.isEmpty()) {
                    data.append('\n');
                }
                data.append(value);
            }
            default -> {
            }
        }
    }

    public void flush() {
        if (!data.isEmpty()) {
            listener.accept(new SseFrame(eventId, eventName, data.toString()));
        }

        eventName = "message";
        data.setLength(0);
    }

    private static String stripSingleLeadingSpace(String raw) {
        if (raw.startsWith(" ")) {
            return raw.substring(1);
        }
        return raw;
    }
}
