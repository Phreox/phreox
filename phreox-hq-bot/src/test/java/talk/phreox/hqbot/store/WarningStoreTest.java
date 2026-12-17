package talk.phreox.hqbot.store;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WarningStoreTest {

    @Test
    void escalatesToOneHourTimeoutOnThirdWarningAndPersistsToDisk(@TempDir Path tempDir) {
        var store = new WarningStore(tempDir);

        var first = store.addWarning("hq", "user-1", "mod-1", "Caps lock spam");
        assertEquals(1, first.totalWarnings());
        assertFalse(first.shouldTimeout());

        var second = store.addWarning("hq", "user-1", "mod-1", "Off-topic flood");
        assertEquals(2, second.totalWarnings());
        assertFalse(second.shouldTimeout());

        var third = store.addWarning("hq", "user-1", "mod-1", "Repeated external invite");
        assertEquals(3, third.totalWarnings());
        assertTrue(third.shouldTimeout());
        assertEquals(Duration.ofHours(1), third.timeoutDuration());

        // Reload from disk into a fresh WarningStore instance to confirm persistence.
        var reloaded = new WarningStore(tempDir);
        assertEquals(3, reloaded.warnings("hq", "user-1").size());
        assertEquals("Repeated external invite", reloaded.warnings("hq", "user-1").get(2).reason());

        assertEquals(3, reloaded.clearWarnings("hq", "user-1"));
        assertTrue(new WarningStore(tempDir).warnings("hq", "user-1").isEmpty());
    }

    @Test
    void tracksSupportTicketLifecycleAndReleaseCursor(@TempDir Path tempDir) {
        var store = new WarningStore(tempDir);

        var ticket = store.createTicket("hq", "chan-ticket-1", "user-42");
        assertTrue(ticket.isOpen());
        assertTrue(store.findOpenTicketByUser("hq", "user-42").isPresent());

        var closed = store.closeTicket("chan-ticket-1");
        assertTrue(closed.isPresent());
        assertFalse(closed.get().isOpen());
        assertTrue(store.findOpenTicketByUser("hq", "user-42").isEmpty());

        store.setLastAnnouncedRelease("0.3.0");
        assertEquals("0.3.0", new WarningStore(tempDir).lastAnnouncedRelease());
    }
}
