package talk.phreox.hqbot;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import talk.phreox.bot.PhreoxBot;
import talk.phreox.bot.automation.AutoMod;
import talk.phreox.bot.command.CommandManager;
import talk.phreox.bot.event.ReadyEvent;
import talk.phreox.bot.message.Embed;
import talk.phreox.hqbot.module.AuditLogger;
import talk.phreox.hqbot.module.CommunityModule;
import talk.phreox.hqbot.module.CustomizerModule;
import talk.phreox.hqbot.module.ModerationModule;
import talk.phreox.hqbot.module.SupportTicketModule;
import talk.phreox.hqbot.module.WelcomeModule;
import talk.phreox.hqbot.store.WarningStore;

import java.time.Clock;
import java.util.Set;

/**
 * Wires and runs Ignis — the official flagship bot for the Phreox HQ space.
 */
public final class IgnisBot implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(IgnisBot.class);

    private final IgnisConfig config;
    private final WarningStore store;
    private final CommandManager commands;
    private final PhreoxBot bot;
    private final AutoMod autoMod;

    public IgnisBot(IgnisConfig config) {
        this.config = config;
        this.store = new WarningStore(config.dataDir());
        this.commands = new CommandManager(config.prefix(), "Ignis", Embed.COLOR_EMBER, Clock.systemUTC());
        this.bot = PhreoxBot.builder()
                .service(config.serviceUrl())
                .token(config.token())
                .commands(commands)
                .on(ReadyEvent.class, this::onReady)
                .onError(error -> LOGGER.warn("Ignis gateway error: {}", error.getMessage()))
                .build();

        var audit = new AuditLogger(config, bot.rest(), bot.cache());
        commands.permissionChecker((spaceId, userId, required) -> checkPermissions(audit, spaceId, userId, required));

        new WelcomeModule(config, bot.rest(), bot.cache()).register(bot.events(), commands);
        this.autoMod = new ModerationModule(bot.rest(), bot.cache(), store, audit).register(bot.events(), commands);
        new SupportTicketModule(bot.rest(), store, audit).register(bot.events(), commands);
        new CustomizerModule(bot.rest(), audit).register(bot.events(), commands);
        new CommunityModule(config, bot.rest(), bot.cache(), store).register(bot.events(), commands, bot.scheduler());
    }

    public IgnisConfig config() {
        return config;
    }

    public WarningStore store() {
        return store;
    }

    public CommandManager commands() {
        return commands;
    }

    public AutoMod autoMod() {
        return autoMod;
    }

    public PhreoxBot sdk() {
        return bot;
    }

    public IgnisBot start() {
        LOGGER.info("Starting Ignis for Phreox HQ (service={}, prefix={})", config.serviceUrl(), config.prefix());
        bot.start();
        return this;
    }

    public void join() throws InterruptedException {
        bot.join();
    }

    @Override
    public void close() {
        LOGGER.info("Shutting down Ignis...");
        bot.close();
    }

    private void onReady(ReadyEvent event) {
        LOGGER.info("Ignis connected as account {} at {}", event.selfId(), event.connectedAt());
        updatePresence();
        registerSlashCommands();
    }

    private void updatePresence() {
        try {
            bot.rest().setPresence("ONLINE", "Guarding Phreox HQ");
        } catch (RuntimeException exception) {
            LOGGER.debug("Could not update bot presence: {}", exception.getMessage());
        }
    }

    private void registerSlashCommands() {
        if (config.hqSpaceId().isEmpty()) {
            return;
        }
        try {
            bot.rest().registerCommands(config.hqSpaceId(), commands.definitions());
            LOGGER.info("Registered {} slash commands for space {}", commands.definitions().size(), config.hqSpaceId());
        } catch (RuntimeException exception) {
            LOGGER.debug("Could not register slash commands on {}: {}", config.hqSpaceId(), exception.getMessage());
        }
    }

    private boolean checkPermissions(AuditLogger audit, String spaceId, String userId, Set<String> required) {
        if (audit.isStaff(spaceId, userId)) {
            return true;
        }
        for (var permission : required) {
            if (!bot.cache().hasPermission(spaceId, userId, permission)) {
                return false;
            }
        }
        return true;
    }
}
