package talk.phreox.migrator.cli;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

/** Parses CLI flags with environment variable fallbacks and formats help output. */
public final class CliParser {

    /** Minimal read-only Discord bot permission bitmask: VIEW_CHANNEL (1024). */
    public static final long READ_ONLY_PERMISSIONS = 1024L;

    private CliParser() {
    }

    public static MigrationConfig parse(String[] args, Map<String, String> env) {
        var discordToken = env.getOrDefault("DISCORD_TOKEN", "");
        var guildId = env.getOrDefault("DISCORD_GUILD_ID", "");
        var phreoxServiceUrl = env.getOrDefault("PHREOX_SERVICE_URL", "");
        var phreoxToken = env.getOrDefault("PHREOX_TOKEN", "");
        var phreoxUsername = env.getOrDefault("PHREOX_USERNAME", "");
        var phreoxPassword = env.getOrDefault("PHREOX_PASSWORD", "");
        var phreoxCode = env.getOrDefault("PHREOX_CODE", "");
        var spaceId = env.getOrDefault("PHREOX_SPACE_ID", "");
        var dryRun = false;
        Path outputFile = null;
        var skipIcon = false;
        var skipEmojis = false;
        var format = MigrationConfig.FORMAT_SPACEDOC;
        var inviteClientId = "";
        var showHelp = false;

        for (int index = 0; index < args.length; index++) {
            var flag = args[index];

            switch (flag) {
                case "-h", "--help" -> showHelp = true;
                case "--dry-run" -> dryRun = true;
                case "--skip-icon" -> skipIcon = true;
                case "--skip-emojis" -> skipEmojis = true;
                case "--format" -> {
                    format = nextValue(args, ++index, flag).trim().toLowerCase(Locale.ROOT);

                    if (!MigrationConfig.FORMAT_SPACEDOC.equals(format) && !MigrationConfig.FORMAT_ARCHIVE.equals(format)) {
                        throw new IllegalArgumentException("Unsupported format: " + format + " (expected 'spacedoc' or 'archive')");
                    }
                }
                case "--discord-token" -> discordToken = nextValue(args, ++index, flag);
                case "--guild-id" -> guildId = nextValue(args, ++index, flag);
                case "--phreox-url" -> phreoxServiceUrl = nextValue(args, ++index, flag);
                case "--phreox-token" -> phreoxToken = nextValue(args, ++index, flag);
                case "--phreox-user" -> phreoxUsername = nextValue(args, ++index, flag);
                case "--phreox-password" -> phreoxPassword = nextValue(args, ++index, flag);
                case "--phreox-code" -> phreoxCode = nextValue(args, ++index, flag);
                case "--space-id" -> spaceId = nextValue(args, ++index, flag);
                case "--output", "-o" -> outputFile = Path.of(nextValue(args, ++index, flag));
                case "--invite-url" -> inviteClientId = nextValue(args, ++index, flag);
                default -> throw new IllegalArgumentException("Unknown option: " + flag);
            }
        }

        return new MigrationConfig(
                discordToken,
                guildId,
                phreoxServiceUrl,
                phreoxToken,
                phreoxUsername,
                phreoxPassword,
                phreoxCode,
                spaceId,
                dryRun,
                outputFile,
                skipIcon,
                skipEmojis,
                format,
                inviteClientId,
                showHelp
        );
    }

    public static void validate(MigrationConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("Missing migration configuration");
        }

        if (MigrationConfig.isBlank(config.discordToken())) {
            throw new IllegalArgumentException("Missing Discord bot token (--discord-token or DISCORD_TOKEN)");
        }

        if (MigrationConfig.isBlank(config.guildId())) {
            throw new IllegalArgumentException("Missing Discord guild ID (--guild-id or DISCORD_GUILD_ID)");
        }

        if (config.dryRun() || config.isArchiveFormat()) {
            return;
        }

        if (MigrationConfig.isBlank(config.phreoxServiceUrl())) {
            throw new IllegalArgumentException("Missing Phreox service URL (--phreox-url or PHREOX_SERVICE_URL)");
        }

        if (!config.hasPhreoxCredentials()) {
            throw new IllegalArgumentException("Missing Phreox credentials (--phreox-token or --phreox-user + --phreox-password)");
        }
    }

    public static String readOnlyInviteUrl(String clientId) {
        return "https://discord.com/oauth2/authorize?client_id=" + clientId + "&scope=bot&permissions=" + READ_ONLY_PERMISSIONS;
    }

    public static String usage() {
        return """
                Phreox Discord Migrator (strictly read-only Discord JDA client)

                Usage:
                  java -jar phreox-discord-migrator.jar [options]

                Discord options (read-only, zero privileged intents):
                  --discord-token <token>     Discord bot token (env: DISCORD_TOKEN)
                  --guild-id <id>             Discord server (guild) ID (env: DISCORD_GUILD_ID)
                  --skip-icon                 Do not download and embed the Discord server icon
                  --skip-emojis               Do not read or download custom Discord server emojis
                  --invite-url <client-id>    Print the minimal read-only bot invite URL (permissions=1024) and exit

                Phreox options:
                  --phreox-url <url>          Phreox service base URL (env: PHREOX_SERVICE_URL)
                  --phreox-token <token>      Phreox bearer session token (env: PHREOX_TOKEN)
                  --phreox-user <username>    Phreox account username (env: PHREOX_USERNAME)
                  --phreox-password <pass>    Phreox account password (env: PHREOX_PASSWORD)
                  --phreox-code <2fa>         Optional 2FA code for login (env: PHREOX_CODE)
                  --space-id <uuid>           Update an existing Phreox space instead of creating a new one (env: PHREOX_SPACE_ID)

                Output & testing:
                  --dry-run                   Map Discord guild without calling Phreox
                  --format <spacedoc|archive> Output format: 'spacedoc' (default) or 'archive' (phreox-space-archive v1)
                  --output, -o <file.json>    Write the mapped JSON to a file
                  --help, -h                  Show this help message
                """;
    }

    private static String nextValue(String[] args, int index, String flag) {
        if (index >= args.length) {
            throw new IllegalArgumentException("Missing value for option: " + flag);
        }

        return args[index];
    }
}
