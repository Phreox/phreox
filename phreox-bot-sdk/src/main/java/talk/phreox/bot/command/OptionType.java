package talk.phreox.bot.command;

/**
 * Supported typed option kinds for unified slash and prefix commands.
 */
public enum OptionType {

    STRING("string"),
    INTEGER("integer"),
    BOOLEAN("boolean"),
    DURATION("duration"),
    USER("user"),
    CHANNEL("channel"),
    ROLE("role");

    private final String wireValue;

    OptionType(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }
}
