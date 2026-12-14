package talk.phreox.migrator.mapping;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;

/** Produces deterministic Phreox IDs ({@code prefix-<6hex>}) from Discord snowflake IDs. */
public final class DeterministicIdGenerator {

    private final Set<String> used = new HashSet<>();

    public String generate(String prefix, String discordId) {
        var attempt = 0;

        while (true) {
            var seed = attempt == 0 ? prefix + ":" + discordId : prefix + ":" + discordId + ":" + attempt;
            var candidate = prefix + "-" + shortHex(seed);

            if (used.add(candidate)) {
                return candidate;
            }

            attempt++;
        }
    }

    private String shortHex(String input) {
        try {
            var digest = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 3);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 algorithm is unavailable", exception);
        }
    }
}
