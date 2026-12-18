package talk.phreox.bot.command;

import talk.phreox.bot.client.PhreoxRestClient;
import talk.phreox.bot.message.Embed;
import talk.phreox.bot.message.MessageCreate;
import talk.phreox.bot.message.Modal;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Execution context passed to a command handler for both prefix messages and native slash commands.
 */
public final class CommandContext {

    private final String spaceId;
    private final String channelId;
    private final String userId;
    private final String messageId;
    private final String commandName;
    private final String rawArgs;
    private final Map<String, Object> parsedOptions;
    private final PhreoxRestClient rest;
    private final boolean slash;
    private final Consumer<MessageCreate> replySink;

    public CommandContext(
            String spaceId,
            String channelId,
            String userId,
            String messageId,
            String commandName,
            String rawArgs,
            Map<String, Object> parsedOptions,
            PhreoxRestClient rest,
            boolean slash,
            Consumer<MessageCreate> replySink
    ) {
        this.spaceId = spaceId;
        this.channelId = channelId;
        this.userId = userId;
        this.messageId = messageId;
        this.commandName = commandName;
        this.rawArgs = rawArgs == null ? "" : rawArgs;
        this.parsedOptions = parsedOptions == null ? Map.of() : Map.copyOf(parsedOptions);
        this.rest = rest;
        this.slash = slash;
        this.replySink = replySink;
    }

    public String spaceId() {
        return spaceId;
    }

    public String channelId() {
        return channelId;
    }

    public String userId() {
        return userId;
    }

    public String messageId() {
        return messageId;
    }

    public String commandName() {
        return commandName;
    }

    public String rawArgs() {
        return rawArgs;
    }

    public PhreoxRestClient rest() {
        return rest;
    }

    public boolean isSlash() {
        return slash;
    }

    public void reply(String text) {
        var builder = MessageCreate.builder().content(text);
        if (messageId != null && !messageId.isBlank()) {
            builder.replyTo(messageId);
        }
        reply(builder.build());
    }

    public void replyEmbed(Embed embed) {
        var builder = MessageCreate.builder().embed(embed);
        if (messageId != null && !messageId.isBlank()) {
            builder.replyTo(messageId);
        }
        reply(builder.build());
    }

    public void reply(MessageCreate message) {
        replySink.accept(message);
    }

    /** Opens an interactive modal dialog for the user who invoked this command. */
    public void openModal(Modal modal) {
        rest.openModal(spaceId, channelId, userId, modal);
    }

    /** Sends a private toast notice to the user who invoked this command. */
    public void sendNotice(String message) {
        rest.sendNotice(spaceId, userId, message);
    }

    /** Sends a styled private toast notice to the user who invoked this command. */
    public void sendNotice(String title, String message, String tone) {
        rest.sendNotice(spaceId, userId, title, message, tone, null);
    }

    public Optional<String> argString(String name) {
        var value = parsedOptions.get(normalize(name));
        if (value == null) {
            return Optional.empty();
        }
        return Optional.of(String.valueOf(value));
    }

    public String argString(String name, String defaultValue) {
        return argString(name).orElse(defaultValue);
    }

    public Optional<Integer> argInt(String name) {
        var value = parsedOptions.get(normalize(name));
        if (value instanceof Integer number) {
            return Optional.of(number);
        }
        return Optional.empty();
    }

    public int argInt(String name, int defaultValue) {
        return argInt(name).orElse(defaultValue);
    }

    public Optional<Boolean> argBoolean(String name) {
        var value = parsedOptions.get(normalize(name));
        if (value instanceof Boolean flag) {
            return Optional.of(flag);
        }
        return Optional.empty();
    }

    public boolean argBoolean(String name, boolean defaultValue) {
        return argBoolean(name).orElse(defaultValue);
    }

    public Optional<Duration> argDuration(String name) {
        var value = parsedOptions.get(normalize(name));
        if (value instanceof Duration duration) {
            return Optional.of(duration);
        }
        return Optional.empty();
    }

    public Optional<String> argUser(String name) {
        return argString(name);
    }

    public Optional<String> argChannel(String name) {
        return argString(name);
    }

    public Optional<String> argRole(String name) {
        return argString(name);
    }

    private static String normalize(String name) {
        return name == null ? "" : name.strip().toLowerCase();
    }
}
