package talk.phreox.migrator.cli;

import java.nio.file.Path;

/** Immutable runtime configuration parsed from CLI flags and environment variables. */
public record MigrationConfig(
        String discordToken,
        String guildId,
        String phreoxServiceUrl,
        String phreoxToken,
        String phreoxUsername,
        String phreoxPassword,
        String phreoxCode,
        String spaceId,
        boolean dryRun,
        Path outputFile,
        boolean skipIcon,
        boolean skipEmojis,
        String format,
        String inviteClientId,
        boolean showHelp
) {

    public static final String FORMAT_SPACEDOC = "spacedoc";
    public static final String FORMAT_ARCHIVE = "archive";

    public boolean isArchiveFormat() {
        return FORMAT_ARCHIVE.equalsIgnoreCase(format);
    }

    public boolean hasPhreoxCredentials() {
        if (!isBlank(phreoxToken)) {
            return true;
        }

        return !isBlank(phreoxUsername) && !isBlank(phreoxPassword);
    }

    public static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
