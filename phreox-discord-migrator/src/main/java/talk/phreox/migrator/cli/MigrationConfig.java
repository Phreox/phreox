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
        String inviteClientId,
        boolean showHelp
) {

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
