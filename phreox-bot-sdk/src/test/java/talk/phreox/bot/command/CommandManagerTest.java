package talk.phreox.bot.command;

import org.junit.jupiter.api.Test;
import talk.phreox.bot.event.CommandEvent;
import talk.phreox.bot.event.MessageCreateEvent;
import talk.phreox.bot.message.Embed;
import talk.phreox.bot.message.MessageCreate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandManagerTest {

    @Test
    void handlesPrefixDurationCooldownAndPermissions() {
        var now = new AtomicReference<>(Instant.parse("2026-12-17T12:00:00Z"));
        var clock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };

        var manager = new CommandManager("!", "Ignis", Embed.COLOR_EMBER, clock);
        manager.permissionChecker((spaceId, userId, permissions) -> userId.equals("mod-1"));

        var captured = new AtomicReference<String>();
        manager.register(CommandSpec.builder("timeout")
                .description("Timeout a member")
                .category("Moderation")
                .cooldown(Duration.ofSeconds(10))
                .requirePermission("moderateMembers")
                .option(CommandOption.user("user", "Target user", true))
                .option(CommandOption.duration("duration", "Duration like 15m/2h/7d", true))
                .option(CommandOption.string("reason", "Reason", false))
                .handler(context -> {
                    var target = context.argUser("user").orElse("");
                    var duration = context.argDuration("duration").orElse(Duration.ZERO);
                    var reason = context.argString("reason", "none");
                    captured.set(target + "|" + duration.toMinutes() + "|" + reason);
                    context.reply("Timed out " + target);
                })
                .build());

        var replies = new ArrayList<MessageCreate>();

        // Non-moderator denied
        var deniedEvent = new MessageCreateEvent("s1", "c1", "m1", 1, "user-2", "!timeout <@u99> 15m spamming", 1000L, null);
        assertTrue(manager.handleMessage(deniedEvent, replies::add));
        assertEquals("Permission Required", replies.getLast().embeds().getFirst().title());

        // Moderator succeeds with 15m duration + trailing reason
        var okEvent = new MessageCreateEvent("s1", "c1", "m2", 2, "mod-1", "!timeout <@u99> 15m repeated spam", 1001L, null);
        assertTrue(manager.handleMessage(okEvent, replies::add));
        assertEquals("u99|15|repeated spam", captured.get());
        assertEquals("Timed out u99", replies.getLast().content());

        // Immediate second call hits cooldown
        var cooldownEvent = new MessageCreateEvent("s1", "c1", "m3", 3, "mod-1", "!timeout u99 2h", 1002L, null);
        assertTrue(manager.handleMessage(cooldownEvent, replies::add));
        assertEquals("Slow Down", replies.getLast().embeds().getFirst().title());

        // Advance clock past cooldown and run via slash CommandEvent with 7d
        now.set(now.get().plusSeconds(11));
        var slashEvent = new CommandEvent("i1", "s1", "c1", "mod-1", "timeout", Map.of("user", "u77", "duration", "7d", "reason", "severe"), null);
        assertTrue(manager.handleSlash(slashEvent, replies::add));
        assertEquals("u77|10080|severe", captured.get());
    }

    @Test
    void generatesRichHelpEmbedForAllCommandsAndSingleCommand() {
        var manager = new CommandManager("!", "Ignis", Embed.COLOR_EMBER, Clock.systemUTC());
        manager.register(CommandSpec.builder("poll")
                .description("Create a live poll")
                .category("Community")
                .option(CommandOption.string("spec", "question | opt1 | opt2", true))
                .handler(context -> context.reply("ok"))
                .build());

        var replies = new ArrayList<MessageCreate>();
        assertTrue(manager.handleMessage(new MessageCreateEvent("s1", "c1", "m1", 1, "u1", "!help", 1000L, null), replies::add));
        var overview = replies.getLast().embeds().getFirst();
        assertEquals("Ignis — Command Reference", overview.title());
        assertTrue(overview.fields().stream().anyMatch(field -> field.name().equals("Community") && field.value().contains("!poll")));

        assertTrue(manager.handleMessage(new MessageCreateEvent("s1", "c1", "m2", 2, "u1", "!help poll", 1001L, null), replies::add));
        var detail = replies.getLast().embeds().getFirst();
        assertEquals("Command: !poll", detail.title());
        assertFalse(manager.handleMessage(new MessageCreateEvent("s1", "c1", "m3", 3, "u1", "hello world", 1002L, null), replies::add));
    }

    @Test
    void parsesCompoundAndSimpleDurations() {
        assertEquals(Duration.ofMinutes(15), DurationParser.parse("15m").orElseThrow());
        assertEquals(Duration.ofHours(2), DurationParser.parse("2h").orElseThrow());
        assertEquals(Duration.ofDays(7), DurationParser.parse("7d").orElseThrow());
        assertEquals(Duration.ofMinutes(90), DurationParser.parse("1h30m").orElseThrow());
        assertTrue(DurationParser.parse("invalid").isEmpty());
    }
}
