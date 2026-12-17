package talk.phreox.bot.event;

import java.time.Instant;

/**
 * Fired when the gateway stream connects and identifies the bot account.
 */
public record ReadyEvent(String selfId, Instant connectedAt) implements BotEvent {
}
