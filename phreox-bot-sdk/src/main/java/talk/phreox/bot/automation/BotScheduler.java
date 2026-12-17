package talk.phreox.bot.automation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Lightweight virtual-thread scheduler for recurring intervals and delayed tasks with graceful shutdown.
 */
public final class BotScheduler implements AutoCloseable {

    public record ScheduledTask(ScheduledFuture<?> future) {

        public boolean cancel() {
            return future.cancel(false);
        }

        public boolean isDone() {
            return future.isDone();
        }
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(BotScheduler.class);

    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(runnable -> {
        var thread = Thread.ofPlatform().name("phreox-scheduler").daemon(true).unstarted(runnable);
        return thread;
    });

    public ScheduledTask every(Duration interval, Runnable task) {
        return every(interval, interval, task);
    }

    public ScheduledTask every(Duration initialDelay, Duration interval, Runnable task) {
        validateDuration(interval, "interval");
        validateTask(task);

        var delayMs = initialDelay == null || initialDelay.isNegative() ? 0L : initialDelay.toMillis();
        var periodMs = Math.max(1L, interval.toMillis());

        var future = timer.scheduleAtFixedRate(
                () -> Thread.ofVirtual().name("phreox-job").start(() -> runSafely(task)),
                delayMs,
                periodMs,
                TimeUnit.MILLISECONDS
        );
        return new ScheduledTask(future);
    }

    public ScheduledTask after(Duration delay, Runnable task) {
        validateTask(task);
        var delayMs = delay == null || delay.isNegative() ? 0L : delay.toMillis();

        var future = timer.schedule(
                () -> Thread.ofVirtual().name("phreox-job").start(() -> runSafely(task)),
                delayMs,
                TimeUnit.MILLISECONDS
        );
        return new ScheduledTask(future);
    }

    @Override
    public void close() {
        timer.shutdownNow();
    }

    private static void runSafely(Runnable task) {
        try {
            task.run();
        } catch (Throwable error) {
            LOGGER.warn("Scheduled bot task failed: {}", error.getMessage(), error);
        }
    }

    private static void validateDuration(Duration duration, String label) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException("Scheduler " + label + " must be positive");
        }
    }

    private static void validateTask(Runnable task) {
        if (task == null) {
            throw new IllegalArgumentException("Scheduled task must not be null");
        }
    }
}
