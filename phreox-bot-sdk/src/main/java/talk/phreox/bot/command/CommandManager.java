package talk.phreox.bot.command;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import talk.phreox.bot.client.CommandDefinition;
import talk.phreox.bot.client.PhreoxRestClient;
import talk.phreox.bot.event.CommandEvent;
import talk.phreox.bot.event.EventBus;
import talk.phreox.bot.event.MessageCreateEvent;
import talk.phreox.bot.message.Embed;
import talk.phreox.bot.message.MessageCreate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Unified command router supporting both prefix commands (e.g. {@code !help}) and native slash {@link CommandEvent}s,
 * with typed option parsing, per-user cooldowns, space permission checks, and an auto-generated {@code /help} embed.
 */
public final class CommandManager {

    @FunctionalInterface
    public interface IPermissionChecker {

        boolean hasPermissions(String spaceId, String userId, Set<String> requiredPermissions);
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(CommandManager.class);

    private final String prefix;
    private final String botName;
    private final int accentColor;
    private final Clock clock;
    private final Map<String, CommandSpec> commands = new LinkedHashMap<>();
    private final Map<String, CommandSpec> aliases = new ConcurrentHashMap<>();
    private final Map<String, Instant> cooldowns = new ConcurrentHashMap<>();
    private volatile IPermissionChecker permissionChecker = (spaceId, userId, permissions) -> true;
    private volatile PhreoxRestClient restClient;

    public CommandManager() {
        this("!", "Phreox Bot", Embed.COLOR_EMBER, Clock.systemUTC());
    }

    public CommandManager(String prefix) {
        this(prefix, "Phreox Bot", Embed.COLOR_EMBER, Clock.systemUTC());
    }

    public CommandManager(String prefix, String botName, int accentColor, Clock clock) {
        this.prefix = prefix == null || prefix.isBlank() ? "!" : prefix.strip();
        this.botName = botName == null || botName.isBlank() ? "Phreox Bot" : botName.strip();
        this.accentColor = accentColor;
        this.clock = clock == null ? Clock.systemUTC() : clock;
        registerBuiltInHelp();
    }

    public String prefix() {
        return prefix;
    }

    public CommandManager permissionChecker(IPermissionChecker checker) {
        if (checker != null) {
            this.permissionChecker = checker;
        }
        return this;
    }

    public CommandManager register(CommandSpec spec) {
        if (spec == null) {
            throw new IllegalArgumentException("CommandSpec must not be null");
        }

        synchronized (commands) {
            commands.put(spec.name(), spec);
        }
        aliases.put(spec.name(), spec);
        for (var alias : spec.aliases()) {
            aliases.put(alias, spec);
        }
        return this;
    }

    public Collection<CommandSpec> commands() {
        synchronized (commands) {
            return Collections.unmodifiableList(new ArrayList<>(commands.values()));
        }
    }

    public List<CommandDefinition> definitions() {
        return commands().stream().map(CommandSpec::toDefinition).toList();
    }

    public void attach(EventBus bus, PhreoxRestClient rest) {
        this.restClient = rest;
        bus.on(MessageCreateEvent.class, event -> handleMessage(event, msg -> rest.sendMessage(event.spaceId(), event.channelId(), msg)));
        bus.on(CommandEvent.class, event -> handleSlash(event, msg -> rest.sendMessage(event.spaceId(), event.channelId(), msg)));
    }

    public boolean handleMessage(MessageCreateEvent event, Consumer<MessageCreate> replySink) {
        if (event == null || event.content() == null) {
            return false;
        }

        var content = event.content().strip();
        if (!content.startsWith(prefix)) {
            return false;
        }

        var withoutPrefix = content.substring(prefix.length()).stripLeading();
        if (withoutPrefix.isEmpty()) {
            return false;
        }

        var firstSpace = withoutPrefix.indexOf(' ');
        var invoked = (firstSpace < 0 ? withoutPrefix : withoutPrefix.substring(0, firstSpace)).toLowerCase();
        var rawArgs = firstSpace < 0 ? "" : withoutPrefix.substring(firstSpace + 1).strip();

        var spec = aliases.get(invoked);
        if (spec == null) {
            return false;
        }

        var rawOptionValues = tokenizeForSpec(spec, rawArgs);
        execute(spec, event.spaceId(), event.channelId(), event.senderId(), event.messageId(), rawArgs, rawOptionValues, false, replySink);
        return true;
    }

    public boolean handleSlash(CommandEvent event, Consumer<MessageCreate> replySink) {
        if (event == null || event.commandName() == null) {
            return false;
        }

        var spec = aliases.get(event.commandName().strip().toLowerCase());
        if (spec == null) {
            return false;
        }

        var rawArgs = String.join(" ", event.options().values());
        execute(spec, event.spaceId(), event.channelId(), event.userId(), null, rawArgs, event.options(), true, replySink);
        return true;
    }

    public Embed buildHelpEmbed(String commandFilter) {
        if (commandFilter != null && !commandFilter.isBlank()) {
            return buildCommandDetailEmbed(commandFilter.strip().toLowerCase());
        }

        var byCategory = new LinkedHashMap<String, List<CommandSpec>>();
        for (var spec : commands()) {
            byCategory.computeIfAbsent(spec.category(), ignored -> new ArrayList<>()).add(spec);
        }

        var embed = Embed.builder()
                .title(botName + " — Command Reference")
                .description("Use `/` slash commands or the `" + prefix + "` prefix. Run `" + prefix + "help <command>` for details.")
                .color(accentColor);

        for (var entry : byCategory.entrySet()) {
            var lines = new StringBuilder();
            for (var spec : entry.getValue()) {
                if (!lines.isEmpty()) {
                    lines.append('\n');
                }
                lines.append('`').append(spec.usage(prefix)).append('`');
                if (!spec.description().isEmpty()) {
                    lines.append(" — ").append(spec.description());
                }
            }
            embed.field(entry.getKey(), lines.toString(), false);
        }

        return embed.footer(botName + " • " + commands().size() + " commands").timestamp(clock.instant()).build();
    }

    private Embed buildCommandDetailEmbed(String lookup) {
        var spec = aliases.get(lookup);
        if (spec == null) {
            return Embed.builder()
                    .title("Unknown Command")
                    .description("No command named `" + lookup + "` was found. Run `" + prefix + "help` to see all commands.")
                    .color(Embed.COLOR_WARNING)
                    .build();
        }

        var embed = Embed.builder()
                .title("Command: " + prefix + spec.name())
                .description(spec.description().isEmpty() ? "No description provided." : spec.description())
                .color(accentColor)
                .field("Usage", "`" + spec.usage(prefix) + "`", false)
                .field("Category", spec.category(), true);

        if (!spec.aliases().isEmpty()) {
            embed.field("Aliases", String.join(", ", spec.aliases()), true);
        }
        if (!spec.cooldown().isZero()) {
            embed.field("Cooldown", DurationParser.format(spec.cooldown()), true);
        }
        if (!spec.options().isEmpty()) {
            var optionLines = new StringBuilder();
            for (var option : spec.options()) {
                if (!optionLines.isEmpty()) {
                    optionLines.append('\n');
                }
                optionLines.append('`').append(option.name()).append("` (").append(option.type().wireValue())
                        .append(option.required() ? ", required" : ", optional").append(")");
                if (!option.description().isEmpty()) {
                    optionLines.append(" — ").append(option.description());
                }
            }
            embed.field("Options", optionLines.toString(), false);
        }

        return embed.build();
    }

    private void execute(
            CommandSpec spec,
            String spaceId,
            String channelId,
            String userId,
            String messageId,
            String rawArgs,
            Map<String, String> rawOptions,
            boolean slash,
            Consumer<MessageCreate> replySink
    ) {
        if (!spec.requiredPermissions().isEmpty() && !permissionChecker.hasPermissions(spaceId, userId, spec.requiredPermissions())) {
            replySink.accept(MessageCreate.of(Embed.builder()
                    .title("Permission Required")
                    .description("You need `" + String.join(", ", spec.requiredPermissions()) + "` to run `" + prefix + spec.name() + "`.")
                    .color(Embed.COLOR_DANGER)
                    .build()));
            return;
        }

        var remaining = checkAndRecordCooldown(spec, userId);
        if (!remaining.isZero()) {
            replySink.accept(MessageCreate.of(Embed.builder()
                    .title("Slow Down")
                    .description("Please wait `" + DurationParser.format(remaining) + "` before using `" + prefix + spec.name() + "` again.")
                    .color(Embed.COLOR_WARNING)
                    .build()));
            return;
        }

        var parsed = new LinkedHashMap<String, Object>();
        for (var option : spec.options()) {
            var raw = rawOptions.get(option.name());
            if (raw == null || raw.isBlank()) {
                if (option.required()) {
                    replySink.accept(MessageCreate.of(Embed.builder()
                            .title("Missing Argument")
                            .description("Missing required option `" + option.name() + "`.\nUsage: `" + spec.usage(prefix) + "`")
                            .color(Embed.COLOR_WARNING)
                            .build()));
                    return;
                }
                continue;
            }

            var converted = convertOption(option, raw);
            if (converted == null) {
                replySink.accept(MessageCreate.of(Embed.builder()
                        .title("Invalid Argument")
                        .description("Could not parse `" + option.name() + "` as `" + option.type().wireValue() + "`: `" + raw + "`")
                        .color(Embed.COLOR_WARNING)
                        .build()));
                return;
            }
            parsed.put(option.name(), converted);
        }

        var context = new CommandContext(spaceId, channelId, userId, messageId, spec.name(), rawArgs, parsed, restClient, slash, replySink);
        try {
            spec.handler().accept(context);
        } catch (RuntimeException exception) {
            LOGGER.warn("Command '{}' failed: {}", spec.name(), exception.getMessage(), exception);
            replySink.accept(MessageCreate.of(Embed.builder()
                    .title("Command Error")
                    .description(exception.getMessage() == null ? "Unexpected error while executing command." : exception.getMessage())
                    .color(Embed.COLOR_DANGER)
                    .build()));
        }
    }

    private Duration checkAndRecordCooldown(CommandSpec spec, String userId) {
        if (spec.cooldown().isZero() || spec.cooldown().isNegative()) {
            return Duration.ZERO;
        }

        var now = clock.instant();
        var key = spec.name() + ":" + userId;
        var until = cooldowns.get(key);

        if (until != null && now.isBefore(until)) {
            var remaining = Duration.between(now, until);
            return remaining.toSeconds() < 1 ? Duration.ofSeconds(1) : remaining;
        }

        cooldowns.put(key, now.plus(spec.cooldown()));
        return Duration.ZERO;
    }

    private static Map<String, String> tokenizeForSpec(CommandSpec spec, String rawArgs) {
        var result = new LinkedHashMap<String, String>();
        var options = spec.options();
        if (options.isEmpty() || rawArgs.isBlank()) {
            return result;
        }

        var remaining = rawArgs.strip();
        for (int index = 0; index < options.size(); index++) {
            if (remaining.isEmpty()) {
                break;
            }

            var option = options.get(index);
            var isLastString = index == options.size() - 1 && option.type() == OptionType.STRING;
            if (isLastString) {
                result.put(option.name(), remaining);
                break;
            }

            var token = nextToken(remaining);
            result.put(option.name(), token.value());
            remaining = token.rest();
        }

        return result;
    }

    private record Token(String value, String rest) {
    }

    private static Token nextToken(String input) {
        if (input.startsWith("\"")) {
            var closing = input.indexOf('"', 1);
            if (closing > 1) {
                return new Token(input.substring(1, closing), input.substring(closing + 1).stripLeading());
            }
        }

        var space = input.indexOf(' ');
        if (space < 0) {
            return new Token(input, "");
        }
        return new Token(input.substring(0, space), input.substring(space + 1).stripLeading());
    }

    private static Object convertOption(CommandOption option, String raw) {
        var trimmed = raw.strip();
        return switch (option.type()) {
            case STRING -> trimmed;
            case INTEGER -> parseInteger(trimmed);
            case BOOLEAN -> parseBoolean(trimmed);
            case DURATION -> DurationParser.parse(trimmed).orElse(null);
            case USER -> stripMention(trimmed, "<@", ">");
            case CHANNEL -> stripMention(trimmed, "<#", ">");
            case ROLE -> stripMention(trimmed, "<@&", ">");
        };
    }

    private static Integer parseInteger(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static Boolean parseBoolean(String value) {
        return switch (value.toLowerCase()) {
            case "true", "yes", "on", "1" -> Boolean.TRUE;
            case "false", "no", "off", "0" -> Boolean.FALSE;
            default -> null;
        };
    }

    private static String stripMention(String value, String prefix, String suffix) {
        if (value.startsWith(prefix) && value.endsWith(suffix) && value.length() > prefix.length() + suffix.length()) {
            var inner = value.substring(prefix.length(), value.length() - suffix.length());
            return inner.startsWith("!") ? inner.substring(1) : inner;
        }
        if (value.startsWith("@") || value.startsWith("#")) {
            return value.substring(1);
        }
        return value;
    }

    private void registerBuiltInHelp() {
        register(CommandSpec.builder("help")
                .description("List available commands or show usage for one command")
                .category("General")
                .aliases("h", "commands")
                .option(CommandOption.string("command", "Specific command name", false))
                .handler(context -> context.replyEmbed(buildHelpEmbed(context.argString("command").orElse(null))))
                .build());
    }
}
