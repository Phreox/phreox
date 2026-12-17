package talk.phreox.bot.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Typed event bus dispatching {@link BotEvent} instances on virtual threads with per-listener error isolation.
 */
public final class EventBus implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(EventBus.class);

    private final Map<Class<?>, List<Consumer<BotEvent>>> listeners = new ConcurrentHashMap<>();
    private final ExecutorService executor;
    private final boolean async;
    private volatile BiConsumer<BotEvent, Throwable> errorHandler;

    public EventBus() {
        this(true, (event, error) -> LOGGER.warn("Listener failed for {}: {}", event.getClass().getSimpleName(), error.getMessage(), error));
    }

    public EventBus(BiConsumer<BotEvent, Throwable> errorHandler) {
        this(true, errorHandler);
    }

    private EventBus(boolean async, BiConsumer<BotEvent, Throwable> errorHandler) {
        this.async = async;
        this.executor = async ? Executors.newVirtualThreadPerTaskExecutor() : null;
        this.errorHandler = errorHandler;
    }

    /** Creates an inline synchronous bus intended for deterministic tests. */
    public static EventBus synchronous() {
        return new EventBus(false, (event, error) -> LOGGER.warn("Listener failed for {}: {}", event.getClass().getSimpleName(), error.getMessage(), error));
    }

    public EventBus onError(BiConsumer<BotEvent, Throwable> errorHandler) {
        if (errorHandler != null) {
            this.errorHandler = errorHandler;
        }
        return this;
    }

    public <E extends BotEvent> EventBus on(Class<E> eventType, Consumer<E> listener) {
        subscribe(eventType, listener);
        return this;
    }

    public <E extends BotEvent> Runnable subscribe(Class<E> eventType, Consumer<E> listener) {
        if (eventType == null) {
            throw new IllegalArgumentException("Event type must not be null");
        }
        if (listener == null) {
            throw new IllegalArgumentException("Listener must not be null");
        }

        Consumer<BotEvent> wrapped = event -> listener.accept(eventType.cast(event));
        var list = listeners.computeIfAbsent(eventType, ignored -> new CopyOnWriteArrayList<>());
        list.add(wrapped);

        return () -> list.remove(wrapped);
    }

    public void publish(BotEvent event) {
        if (event == null) {
            return;
        }

        dispatchType(event.getClass(), event);
        if (!event.getClass().equals(BotEvent.class)) {
            dispatchType(BotEvent.class, event);
        }
    }

    private void dispatchType(Class<?> key, BotEvent event) {
        var matched = listeners.get(key);
        if (matched == null || matched.isEmpty()) {
            return;
        }

        for (var listener : matched) {
            if (!async) {
                invokeSafely(listener, event);
                continue;
            }
            executor.execute(() -> invokeSafely(listener, event));
        }
    }

    private void invokeSafely(Consumer<BotEvent> listener, BotEvent event) {
        try {
            listener.accept(event);
        } catch (Throwable error) {
            var handler = this.errorHandler;
            if (handler != null) {
                handler.accept(event, error);
            }
        }
    }

    @Override
    public void close() {
        if (executor == null) {
            return;
        }
        executor.shutdown();
        try {
            if (!executor.awaitTermination(250, TimeUnit.MILLISECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException exception) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
