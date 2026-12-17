package talk.phreox.bot.automation;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AutoModTest {

    @Test
    void detectsSlidingWindowFloodAndResetsAfterWindow() {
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

        var autoMod = AutoMod.builder()
                .spamThreshold(3, Duration.ofSeconds(5))
                .clock(clock)
                .build();

        assertTrue(autoMod.evaluate("s1", "c1", "u1", "m1", "hi 1").isEmpty());
        assertTrue(autoMod.evaluate("s1", "c1", "u1", "m2", "hi 2").isEmpty());
        assertTrue(autoMod.evaluate("s1", "c1", "u1", "m3", "hi 3").isEmpty());

        var violation = autoMod.evaluate("s1", "c1", "u1", "m4", "hi 4");
        assertTrue(violation.isPresent());
        assertEquals(AutoMod.Rule.SPAM_FLOOD, violation.get().rule());

        // Advance beyond the 5-second window; normal messaging allowed again.
        now.set(now.get().plusSeconds(6));
        assertTrue(autoMod.evaluate("s1", "c1", "u1", "m5", "calm again").isEmpty());
    }

    @Test
    void blocksExternalInvitesWhileAllowingPhreoxDomainsAndExemptUsers() {
        var autoMod = AutoMod.builder()
                .disableSpamDetection()
                .blockExternalInvites(true)
                .exemptUsers((spaceId, userId) -> userId.equals("staff-1"))
                .build();

        var discord = autoMod.evaluate("s1", "c1", "u1", "m1", "Join my server at https://discord.gg/abc123");
        assertTrue(discord.isPresent());
        assertEquals(AutoMod.Rule.EXTERNAL_INVITE, discord.get().rule());

        var telegram = autoMod.evaluate("s1", "c1", "u1", "m2", "Come to t.me/+secretinvite");
        assertTrue(telegram.isPresent());
        assertEquals(AutoMod.Rule.EXTERNAL_INVITE, telegram.get().rule());

        // Official Phreox domains are allowlisted
        assertTrue(autoMod.evaluate("s1", "c1", "u1", "m3", "Share https://phreox.talk/hq with friends!").isEmpty());
        assertTrue(autoMod.evaluate("s1", "c1", "u1", "m4", "Docs at https://phreox.com/invite/guide").isEmpty());

        // Exempt staff can post anything
        assertTrue(autoMod.evaluate("s1", "c1", "staff-1", "m5", "Migrating from https://discord.gg/old").isEmpty());
    }
}
