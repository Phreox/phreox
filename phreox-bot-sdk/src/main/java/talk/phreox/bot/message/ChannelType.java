package talk.phreox.bot.message;

/**
 * Space channel kinds supported by channel select menus and modal channel inputs.
 */
public enum ChannelType {

    TEXT("text"),
    ANNOUNCEMENT("announcement"),
    VOICE("voice"),
    FORUM("forum");

    private final String wire;

    ChannelType(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }
}
