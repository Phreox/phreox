package talk.phreox.migrator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import talk.phreox.migrator.cli.CliParser;
import talk.phreox.migrator.cli.MigrationConfig;
import talk.phreox.migrator.discord.DiscordGuildReader;
import talk.phreox.migrator.discord.IconDownloader;
import talk.phreox.migrator.mapping.DiscordToPhreoxMapper;
import talk.phreox.migrator.model.SpaceArchiveDoc;
import talk.phreox.migrator.model.SpaceDoc;
import talk.phreox.migrator.phreox.PhreoxServiceClient;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** CLI entry point for migrating a Discord server (read-only) into a Phreox space. */
public final class DiscordMigratorMain {

    private static final Logger LOGGER = LoggerFactory.getLogger(DiscordMigratorMain.class);

    private DiscordMigratorMain() {
    }

    public static void main(String[] args) {
        try {
            run(args);
        } catch (IllegalArgumentException exception) {
            System.err.println("Error: " + exception.getMessage());
            System.err.println();
            System.err.println(CliParser.usage());
            System.exit(1);
        } catch (Exception exception) {
            LOGGER.error("Migration failed: {}", exception.getMessage(), exception);
            System.exit(1);
        }
    }

    static void run(String[] args) throws Exception {
        var config = CliParser.parse(args, System.getenv());

        if (config.showHelp()) {
            System.out.println(CliParser.usage());
            return;
        }

        if (!MigrationConfig.isBlank(config.inviteClientId())) {
            System.out.println("Read-only Discord bot invite URL (VIEW_CHANNEL = 1024):");
            System.out.println(CliParser.readOnlyInviteUrl(config.inviteClientId().trim()));
            return;
        }

        CliParser.validate(config);

        var mapper = new ObjectMapper();
        var reader = new DiscordGuildReader();
        var snapshot = reader.read(config.discordToken(), config.guildId(), !config.skipEmojis());
        var downloader = new IconDownloader();

        String logoDataUrl = null;

        if (!config.skipIcon()) {
            logoDataUrl = downloader.downloadAsDataUrl(snapshot.iconUrl());
        }

        Map<String, String> emojiDataUrls = config.skipEmojis()
                ? Map.of()
                : downloader.downloadEmojis(snapshot.emojis());

        var spaceMapper = new DiscordToPhreoxMapper();

        if (config.isArchiveFormat()) {
            var document = spaceMapper.map(snapshot, null, logoDataUrl, emojiDataUrls);
            var archive = SpaceArchiveDoc.fromSpaceDoc(document, System.currentTimeMillis());
            writeOutput(config.outputFile(), archive, "phreox-space-archive JSON", mapper, true);
            logSummary("Exported phreox-space-archive v1", document);
            return;
        }

        if (config.dryRun()) {
            var document = spaceMapper.map(snapshot, null, logoDataUrl, emojiDataUrls);
            writeOutput(config.outputFile(), document, "SpaceDoc JSON", mapper, true);
            logSummary("Dry-run mapped", document);
            return;
        }

        try (var client = new PhreoxServiceClient(config.phreoxServiceUrl(), mapper)) {
            var auth = resolveAuth(client, config);
            var document = spaceMapper.map(snapshot, auth.ownerId(), logoDataUrl, emojiDataUrls);

            writeOutput(config.outputFile(), document, "SpaceDoc JSON", mapper, false);
            pushToPhreox(client, auth.token(), config.spaceId(), document);
        }
    }

    private record ResolvedAuth(String token, String ownerId) {
    }

    private static ResolvedAuth resolveAuth(PhreoxServiceClient client, MigrationConfig config)
            throws IOException, InterruptedException {
        var token = config.phreoxToken();

        if (MigrationConfig.isBlank(token)) {
            var session = client.login(config.phreoxUsername(), config.phreoxPassword(), config.phreoxCode());
            token = session.token();
        }

        var account = client.me(token);
        LOGGER.info("Authenticated with Phreox as '{}' ({})", account.username(), account.id());

        return new ResolvedAuth(token, account.id());
    }

    private static void pushToPhreox(PhreoxServiceClient client, String token, String spaceId, SpaceDoc document)
            throws IOException, InterruptedException {
        if (MigrationConfig.isBlank(spaceId)) {
            var created = client.createSpace(token, document);
            logSummary("Created Phreox space " + created.id() + " (v" + created.version() + ")", document);
            return;
        }

        var existing = client.getSpace(token, spaceId);
        var updated = client.updateSpace(token, spaceId, document, existing.version());
        logSummary("Updated Phreox space " + updated.id() + " (v" + updated.version() + ")", document);
    }

    private static void writeOutput(Path outputFile, Object document, String label, ObjectMapper mapper, boolean printIfNoFile)
            throws IOException {
        if (outputFile == null && !printIfNoFile) {
            return;
        }

        var json = mapper.writerWithDefaultPrettyPrinter().writeValueAsString(document);

        if (outputFile == null) {
            System.out.println(json);
            return;
        }

        var parent = outputFile.toAbsolutePath().getParent();

        if (parent != null) {
            Files.createDirectories(parent);
        }

        Files.writeString(outputFile, json);
        LOGGER.info("Wrote {} to {}", label, outputFile);
    }

    private static void logSummary(String action, SpaceDoc document) {
        var categories = document.server().layout().size();
        var channels = document.server().layout().stream()
                .mapToInt(category -> category.channels().size())
                .sum();
        var roles = document.server().roles().size();
        var overrides = document.server().channelOverrides().size();
        var emojis = document.server().emojis().size();

        LOGGER.info("{}: name='{}', roles={}, categories={}, channels={}, overrideTargets={}, emojis={}",
                action, document.space().name(), roles, categories, channels, overrides, emojis);
    }
}
