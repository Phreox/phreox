package talk.phreox.hqbot.store;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PollRenderingTest {

    @Test
    void votesSwitchCleanlyAndRenderUnicodeProgressBars(@TempDir Path tempDir) {
        var store = new WarningStore(tempDir);
        var poll = store.createPoll("hq", "general", "msg-1", "Best OS for Phreox?", List.of("Linux", "Windows", "macOS"));

        assertEquals("░░░░░░░░░░░░", PollRecord.renderProgressBar(0, 0, 12));
        assertEquals("██████░░░░░░", PollRecord.renderProgressBar(1, 2, 12));
        assertEquals("████████████", PollRecord.renderProgressBar(4, 4, 12));

        var afterVote1 = store.vote(poll.id(), "u1", 0).orElseThrow();
        var afterVote2 = store.vote(poll.id(), "u2", 0).orElseThrow();
        var afterVote3 = store.vote(poll.id(), "u3", 1).orElseThrow();
        assertEquals(2, afterVote3.countFor(0));
        assertEquals(1, afterVote3.countFor(1));
        assertEquals(3, afterVote3.totalVotes());

        // Switching u2 from option 0 to option 2 updates totals accurately
        var switched = store.vote(poll.id(), "u2", 2).orElseThrow();
        assertEquals(1, switched.countFor(0));
        assertEquals(1, switched.countFor(1));
        assertEquals(1, switched.countFor(2));
        assertEquals(3, switched.totalVotes());

        // Clicking same option again toggles vote off
        var toggledOff = store.vote(poll.id(), "u2", 2).orElseThrow();
        assertEquals(0, toggledOff.countFor(2));
        assertEquals(2, toggledOff.totalVotes());

        var embed = toggledOff.toEmbed();
        assertEquals("📊 Best OS for Phreox?", embed.title());
        assertTrue(embed.description().contains("██████░░░░░░"));
        assertTrue(embed.description().contains("50%"));
        assertEquals(3, toggledOff.toActionRow().components().size());
        assertEquals(1, afterVote1.totalVotes());
        assertEquals(2, afterVote2.totalVotes());
    }
}
