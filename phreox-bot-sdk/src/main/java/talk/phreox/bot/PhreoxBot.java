package talk.phreox.bot;

import talk.phreox.bot.automation.AutoMod;
import talk.phreox.bot.automation.BotScheduler;
import talk.phreox.bot.automation.SpaceCache;
import talk.phreox.bot.client.GatewayClient;
import talk.phreox.bot.client.PhreoxRestClient;
import talk.phreox.bot.command.CommandManager;
import talk.phreox.bot.command.CommandSpec;
import talk.phreox.bot.event.BotEvent;
import talk.phreox.bot.event.EventBus;
import talk.phreox.bot.event.MessageCreateEvent;
import talk.phreox.bot.message.MessageCreate;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * High-level Phreox bot runtime uniting REST, SSE gateway, typed {@link EventBus}, unified {@link CommandManager},
 * {@link SpaceCache}, {@link BotScheduler}, and {@link AutoMod} while remaining 100% backwards compatible with the
 * minimal {@code PhreoxBot.builder().token(...).onMessage(...).build()} API.
 */
public final class PhreoxBot implements AutoCloseable {

    public static final String DEFAULT_SERVICE = "https://service.phreox.talk";

    private final PhreoxRestClient rest;
    private final EventBus eventBus;
    private final GatewayClient gateway;
    private final SpaceCache cache;
    private final BotScheduler scheduler;
    private final CommandManager commands;

    private PhreoxBot(
            PhreoxRestClient rest,
            EventBus eventBus,
            GatewayClient gateway,
            SpaceCache cache,
            BotScheduler scheduler,
            CommandManager commands
    ) {
        this.rest = rest;
        this.eventBus = eventBus;
        this.gateway = gateway;
        this.cache = cache;
        this.scheduler = scheduler;
        this.commands = commands;
    }

    public static Builder builder() {
        return new Builder();
    }

    public PhreoxRestClient rest() {
        return rest;
    }

    public EventBus events() {
        return eventBus;
    }

    public GatewayClient gateway() {
        return gateway;
    }

    public SpaceCache cache() {
        return cache;
    }

    public BotScheduler scheduler() {
        return scheduler;
    }

    public CommandManager commands() {
        return commands;
    }

    public String selfId() {
        return gateway.selfId();
    }

    /** Starts listening on the gateway stream. */
    public synchronized PhreoxBot start() {
        gateway.start();
        return this;
    }

    /** Waits until the bot stops. */
    public void join() throws InterruptedException {
        gateway.join();
    }

    @Override
    public void close() {
        gateway.close();
        scheduler.close();
        eventBus.close();
    }

    /** Writes a plain text message into a channel of a space. */
    public void send(String spaceId, String channelId, String text) {
        rest.sendMessage(spaceId, channelId, text);
    }

    /** Writes a rich message (embeds, components, reply, ephemeral) into a channel of a space. */
    public JsonNode send(String spaceId, String channelId, MessageCreate message) {
        return rest.sendMessage(spaceId, channelId, message);
    }

    public static final class Builder {

        private record ListenerRegistration<E extends BotEvent>(Class<E> type, Consumer<E> listener) {

            void registerOn(EventBus bus) {
                bus.on(type, listener);
            }
        }

        private String service = DEFAULT_SERVICE;
        private String token;
        private Consumer<BotMessage> legacyHandler;
        private Consumer<Exception> errors = exception -> System.err.println("phreox-bot: " + exception.getMessage());
        private CommandManager commandManager;
        private AutoMod autoMod;
        private final List<ListenerRegistration<?>> listeners = new ArrayList<>();
        private final List<CommandSpec> commandSpecs = new ArrayList<>();

        /** The address of the Phreox service; {@value DEFAULT_SERVICE} by default. */
        public Builder service(String service) {
            this.service = service;
            return this;
        }

        /** The token of the bot. */
        public Builder token(String token) {
            this.token = token;
            return this;
        }

        /** Legacy callback for every new message from another account. */
        public Builder onMessage(Consumer<BotMessage> handler) {
            this.legacyHandler = handler;
            return this;
        }

        /** Registers a typed listener for any {@link BotEvent}. */
        public <E extends BotEvent> Builder on(Class<E> eventType, Consumer<E> listener) {
            this.listeners.add(new ListenerRegistration<>(eventType, listener));
            return this;
        }

        /** Uses a custom {@link CommandManager} instance. */
        public Builder commands(CommandManager commandManager) {
            this.commandManager = commandManager;
            return this;
        }

        /** Registers a command directly on the bot's {@link CommandManager}. */
        public Builder command(CommandSpec spec) {
            if (spec != null) {
                this.commandSpecs.add(spec);
            }
            return this;
        }

        /** Attaches an {@link AutoMod} instance to inspect incoming messages. */
        public Builder autoMod(AutoMod autoMod) {
            this.autoMod = autoMod;
            return this;
        }

        /** Called for gateway connection or event parsing errors. */
        public Builder onError(Consumer<Exception> errors) {
            if (errors != null) {
                this.errors = errors;
            }
            return this;
        }

        public PhreoxBot build() {
            if (token == null || token.isBlank()) {
                throw new IllegalArgumentException("A bot needs its token");
            }

            var serviceUri = URI.create(service.replaceAll("/+$", ""));
            var cleanToken = token.strip();
            var rest = new PhreoxRestClient(serviceUri, cleanToken);
            var bus = new EventBus();
            var cache = new SpaceCache(rest);
            var scheduler = new BotScheduler();
            var gateway = new GatewayClient(rest, bus, cleanToken, errors);
            var commands = commandManager != null ? commandManager : new CommandManager();

            cache.attach(bus);

            for (var spec : commandSpecs) {
                commands.register(spec);
            }

            if (commandManager != null || !commandSpecs.isEmpty()) {
                commands.attach(bus, rest);
            }

            if (autoMod != null) {
                autoMod.attach(bus);
            }

            if (legacyHandler != null) {
                BotMessage.Replier replier = rest::sendMessage;
                bus.on(MessageCreateEvent.class, event -> legacyHandler.accept(new BotMessage(
                        event.spaceId(),
                        event.channelId(),
                        event.messageId(),
                        event.seq(),
                        event.senderId(),
                        event.content(),
                        event.createdAt(),
                        replier
                )));
            }

            for (var registration : listeners) {
                registration.registerOn(bus);
            }

            return new PhreoxBot(rest, bus, gateway, cache, scheduler, commands);
        }
    }
}
