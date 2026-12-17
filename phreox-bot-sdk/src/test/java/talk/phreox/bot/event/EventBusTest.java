package talk.phreox.bot.event;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventBusTest {

    @Test
    void dispatchesOnVirtualThreadsWithErrorIsolation() throws Exception {
        var errors = new CopyOnWriteArrayList<Throwable>();
        var ranOnVirtualThread = new AtomicBoolean(false);
        var latch = new CountDownLatch(2);

        try (var bus = new EventBus((event, error) -> {
            errors.add(error);
            latch.countDown();
        })) {
            bus.on(ReadyEvent.class, event -> {
                throw new IllegalStateException("boom");
            });
            bus.on(ReadyEvent.class, event -> {
                ranOnVirtualThread.set(Thread.currentThread().isVirtual());
                latch.countDown();
            });

            bus.publish(new ReadyEvent("bot-1", Instant.now()));

            assertTrue(latch.await(3, TimeUnit.SECONDS));
            assertEquals(1, errors.size());
            assertEquals("boom", errors.getFirst().getMessage());
            assertTrue(ranOnVirtualThread.get());
        }
    }

    @Test
    void unsubscribeStopsFutureDelivery() {
        var seen = new CopyOnWriteArrayList<String>();
        try (var bus = EventBus.synchronous()) {
            var unsubscribe = bus.subscribe(MemberJoinEvent.class, event -> seen.add(event.userId()));

            bus.publish(new MemberJoinEvent("s1", "u1", Instant.now()));
            unsubscribe.run();
            bus.publish(new MemberJoinEvent("s1", "u2", Instant.now()));

            assertEquals(1, seen.size());
            assertEquals("u1", seen.getFirst());
        }
    }
}
