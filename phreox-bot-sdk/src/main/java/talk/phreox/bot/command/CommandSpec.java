package talk.phreox.bot.command;

import talk.phreox.bot.client.CommandDefinition;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Declarative specification of a unified prefix + slash bot command.
 */
public record CommandSpec(
        String name,
        String description,
        String category,
        List<String> aliases,
        List<CommandOption> options,
        Duration cooldown,
        Set<String> requiredPermissions,
        Consumer<CommandContext> handler
) {

    public CommandSpec {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Command name must not be blank");
        }
        if (handler == null) {
            throw new IllegalArgumentException("Command handler must not be null");
        }
        name = name.strip().toLowerCase();
        description = description == null ? "" : description.strip();
        category = category == null || category.isBlank() ? "General" : category.strip();
        aliases = aliases == null ? List.of() : aliases.stream().map(alias -> alias.strip().toLowerCase()).filter(alias -> !alias.isEmpty()).toList();
        options = options == null ? List.of() : List.copyOf(options);
        cooldown = cooldown == null ? Duration.ZERO : cooldown;
        requiredPermissions = requiredPermissions == null ? Set.of() : Set.copyOf(requiredPermissions);
    }

    public static Builder builder(String name) {
        return new Builder(name);
    }

    public CommandDefinition toDefinition() {
        var defs = options.stream().map(CommandOption::toDefinition).toList();
        return new CommandDefinition(name, description, defs);
    }

    public String usage(String prefix) {
        var builder = new StringBuilder(prefix).append(name);
        for (var option : options) {
            builder.append(' ');
            builder.append(option.required() ? '<' : '[');
            builder.append(option.name());
            builder.append(option.required() ? '>' : ']');
        }
        return builder.toString();
    }

    public static final class Builder {

        private final String name;
        private String description = "";
        private String category = "General";
        private final List<String> aliases = new ArrayList<>();
        private final List<CommandOption> options = new ArrayList<>();
        private Duration cooldown = Duration.ZERO;
        private final Set<String> requiredPermissions = new LinkedHashSet<>();
        private Consumer<CommandContext> handler;

        private Builder(String name) {
            this.name = name;
        }

        public Builder description(String description) {
            this.description = description;
            return this;
        }

        public Builder category(String category) {
            this.category = category;
            return this;
        }

        public Builder aliases(String... aliases) {
            if (aliases != null) {
                this.aliases.addAll(List.of(aliases));
            }
            return this;
        }

        public Builder option(CommandOption option) {
            if (option != null) {
                this.options.add(option);
            }
            return this;
        }

        public Builder cooldown(Duration cooldown) {
            this.cooldown = cooldown == null ? Duration.ZERO : cooldown;
            return this;
        }

        public Builder requirePermission(String permission) {
            if (permission != null && !permission.isBlank()) {
                this.requiredPermissions.add(permission.strip());
            }
            return this;
        }

        public Builder handler(Consumer<CommandContext> handler) {
            this.handler = handler;
            return this;
        }

        public CommandSpec build() {
            return new CommandSpec(name, description, category, aliases, options, cooldown, requiredPermissions, handler);
        }
    }
}
