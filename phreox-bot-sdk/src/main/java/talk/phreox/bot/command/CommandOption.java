package talk.phreox.bot.command;

import talk.phreox.bot.client.CommandDefinition;

/**
 * Typed argument declaration on a {@link CommandSpec}.
 */
public record CommandOption(String name, String description, OptionType type, boolean required) {

    public CommandOption {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("CommandOption name must not be blank");
        }
        if (type == null) {
            throw new IllegalArgumentException("CommandOption type is required");
        }
        name = name.strip().toLowerCase();
        description = description == null ? "" : description.strip();
    }

    public static CommandOption string(String name, String description, boolean required) {
        return new CommandOption(name, description, OptionType.STRING, required);
    }

    public static CommandOption integer(String name, String description, boolean required) {
        return new CommandOption(name, description, OptionType.INTEGER, required);
    }

    public static CommandOption bool(String name, String description, boolean required) {
        return new CommandOption(name, description, OptionType.BOOLEAN, required);
    }

    public static CommandOption duration(String name, String description, boolean required) {
        return new CommandOption(name, description, OptionType.DURATION, required);
    }

    public static CommandOption user(String name, String description, boolean required) {
        return new CommandOption(name, description, OptionType.USER, required);
    }

    public static CommandOption channel(String name, String description, boolean required) {
        return new CommandOption(name, description, OptionType.CHANNEL, required);
    }

    public static CommandOption role(String name, String description, boolean required) {
        return new CommandOption(name, description, OptionType.ROLE, required);
    }

    public CommandDefinition.OptionDefinition toDefinition() {
        return new CommandDefinition.OptionDefinition(name, description, type.wireValue(), required);
    }
}
