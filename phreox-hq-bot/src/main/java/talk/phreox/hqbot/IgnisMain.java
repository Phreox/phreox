package talk.phreox.hqbot;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Standalone entry point for the Phreox HQ flagship bot (Ignis).
 */
public final class IgnisMain {

    private static final Logger LOGGER = LoggerFactory.getLogger(IgnisMain.class);

    private IgnisMain() {
    }

    public static void main(String[] args) throws InterruptedException {
        IgnisConfig config;
        try {
            config = IgnisConfig.load(System.getenv(), args);
        } catch (IllegalArgumentException exception) {
            LOGGER.error("Configuration error: {}", exception.getMessage());
            System.exit(1);
            return;
        }

        try (var ignis = new IgnisBot(config)) {
            Runtime.getRuntime().addShutdownHook(Thread.ofPlatform().name("ignis-shutdown").unstarted(ignis::close));
            ignis.start().join();
        }
    }
}
