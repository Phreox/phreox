package talk.phreox.hqbot.store;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Thread-safe JSON-backed state store for Ignis warnings (with 3-strike 1h timeout auto-escalation),
 * support tickets, interactive polls, and the last announced Phreox release version.
 */
public final class WarningStore {

    public static final int ESCALATION_THRESHOLD = 3;
    public static final Duration ESCALATION_TIMEOUT = Duration.ofHours(1);

    public record EscalationResult(
            WarningRecord warning,
            int totalWarnings,
            boolean shouldTimeout,
            Duration timeoutDuration
    ) {
    }

    private record PersistedState(
            List<WarningRecord> warnings,
            List<TicketRecord> tickets,
            List<PollRecord> polls,
            String lastAnnouncedRelease
    ) {
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(WarningStore.class);

    private final Path stateFile;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Clock clock;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    private final List<WarningRecord> warnings = new ArrayList<>();
    private final List<TicketRecord> tickets = new ArrayList<>();
    private final Map<String, PollRecord> polls = new LinkedHashMap<>();
    private String lastAnnouncedRelease = "";

    public WarningStore(Path dataDir) {
        this(dataDir, Clock.systemUTC());
    }

    public WarningStore(Path dataDir, Clock clock) {
        this.stateFile = dataDir.resolve("ignis-state.json");
        this.clock = clock == null ? Clock.systemUTC() : clock;
        loadFromDisk();
    }

    // ---- Warnings & Auto-Escalation ----------------------------------------------------------------------------------

    public EscalationResult addWarning(String spaceId, String userId, String moderatorId, String reason) {
        lock.writeLock().lock();
        try {
            var warning = new WarningRecord(
                    shortId(),
                    spaceId,
                    userId,
                    moderatorId,
                    reason == null || reason.isBlank() ? "No reason provided" : reason.strip(),
                    clock.instant()
            );
            warnings.add(warning);
            var count = countWarningsUnlocked(spaceId, userId);
            saveToDiskUnlocked();

            var escalate = count >= ESCALATION_THRESHOLD && count % ESCALATION_THRESHOLD == 0;
            return new EscalationResult(warning, count, escalate, escalate ? ESCALATION_TIMEOUT : Duration.ZERO);
        } finally {
            lock.writeLock().unlock();
        }
    }

    public List<WarningRecord> warnings(String spaceId, String userId) {
        lock.readLock().lock();
        try {
            return warnings.stream()
                    .filter(item -> item.spaceId().equals(spaceId) && item.userId().equals(userId))
                    .toList();
        } finally {
            lock.readLock().unlock();
        }
    }

    public int clearWarnings(String spaceId, String userId) {
        lock.writeLock().lock();
        try {
            var before = warnings.size();
            warnings.removeIf(item -> item.spaceId().equals(spaceId) && item.userId().equals(userId));
            var removed = before - warnings.size();
            if (removed > 0) {
                saveToDiskUnlocked();
            }
            return removed;
        } finally {
            lock.writeLock().unlock();
        }
    }

    // ---- Support Tickets ---------------------------------------------------------------------------------------------

    public TicketRecord createTicket(String spaceId, String channelId, String openerId) {
        lock.writeLock().lock();
        try {
            var ticket = new TicketRecord(shortId(), spaceId, channelId, openerId, "OPEN", clock.instant(), null);
            tickets.add(ticket);
            saveToDiskUnlocked();
            return ticket;
        } finally {
            lock.writeLock().unlock();
        }
    }

    public Optional<TicketRecord> findOpenTicketByUser(String spaceId, String openerId) {
        lock.readLock().lock();
        try {
            return tickets.stream()
                    .filter(ticket -> ticket.isOpen() && ticket.spaceId().equals(spaceId) && ticket.openerId().equals(openerId))
                    .findFirst();
        } finally {
            lock.readLock().unlock();
        }
    }

    public Optional<TicketRecord> findTicketByChannel(String channelId) {
        lock.readLock().lock();
        try {
            return tickets.stream()
                    .filter(ticket -> ticket.channelId().equals(channelId))
                    .findFirst();
        } finally {
            lock.readLock().unlock();
        }
    }

    public Optional<TicketRecord> closeTicket(String channelId) {
        lock.writeLock().lock();
        try {
            for (int index = 0; index < tickets.size(); index++) {
                var current = tickets.get(index);
                if (!current.channelId().equals(channelId) || !current.isOpen()) {
                    continue;
                }
                var closed = new TicketRecord(
                        current.id(),
                        current.spaceId(),
                        current.channelId(),
                        current.openerId(),
                        "CLOSED",
                        current.createdAt(),
                        clock.instant()
                );
                tickets.set(index, closed);
                saveToDiskUnlocked();
                return Optional.of(closed);
            }
            return Optional.empty();
        } finally {
            lock.writeLock().unlock();
        }
    }

    // ---- Interactive Polls -------------------------------------------------------------------------------------------

    public PollRecord createPoll(String spaceId, String channelId, String messageId, String question, List<String> options) {
        lock.writeLock().lock();
        try {
            var poll = new PollRecord(shortId(), spaceId, channelId, messageId, question, options, Map.of(), clock.instant());
            polls.put(poll.id(), poll);
            saveToDiskUnlocked();
            return poll;
        } finally {
            lock.writeLock().unlock();
        }
    }

    public PollRecord attachPollMessageId(String pollId, String messageId) {
        lock.writeLock().lock();
        try {
            var existing = polls.get(pollId);
            if (existing == null) {
                return null;
            }
            var updated = new PollRecord(
                    existing.id(),
                    existing.spaceId(),
                    existing.channelId(),
                    messageId,
                    existing.question(),
                    existing.options(),
                    existing.votes(),
                    existing.createdAt()
            );
            polls.put(pollId, updated);
            saveToDiskUnlocked();
            return updated;
        } finally {
            lock.writeLock().unlock();
        }
    }

    public Optional<PollRecord> findPoll(String pollId) {
        lock.readLock().lock();
        try {
            return Optional.ofNullable(polls.get(pollId));
        } finally {
            lock.readLock().unlock();
        }
    }

    public Optional<PollRecord> vote(String pollId, String userId, int optionIndex) {
        lock.writeLock().lock();
        try {
            var existing = polls.get(pollId);
            if (existing == null || optionIndex < 0 || optionIndex >= existing.options().size()) {
                return Optional.empty();
            }

            var updatedVotes = new LinkedHashMap<>(existing.votes());
            var previous = updatedVotes.get(userId);
            if (previous != null && previous == optionIndex) {
                updatedVotes.remove(userId);
            }
            if (previous == null || previous != optionIndex) {
                updatedVotes.put(userId, optionIndex);
            }

            var updated = new PollRecord(
                    existing.id(),
                    existing.spaceId(),
                    existing.channelId(),
                    existing.messageId(),
                    existing.question(),
                    existing.options(),
                    updatedVotes,
                    existing.createdAt()
            );
            polls.put(pollId, updated);
            saveToDiskUnlocked();
            return Optional.of(updated);
        } finally {
            lock.writeLock().unlock();
        }
    }

    // ---- Release Watcher Cursor --------------------------------------------------------------------------------------

    public String lastAnnouncedRelease() {
        lock.readLock().lock();
        try {
            return lastAnnouncedRelease;
        } finally {
            lock.readLock().unlock();
        }
    }

    public void setLastAnnouncedRelease(String version) {
        lock.writeLock().lock();
        try {
            this.lastAnnouncedRelease = version == null ? "" : version.strip();
            saveToDiskUnlocked();
        } finally {
            lock.writeLock().unlock();
        }
    }

    // ---- Persistence -------------------------------------------------------------------------------------------------

    private int countWarningsUnlocked(String spaceId, String userId) {
        var count = 0;
        for (var item : warnings) {
            if (item.spaceId().equals(spaceId) && item.userId().equals(userId)) {
                count++;
            }
        }
        return count;
    }

    private void loadFromDisk() {
        if (!Files.exists(stateFile)) {
            return;
        }
        lock.writeLock().lock();
        try {
            var state = mapper.readValue(Files.readString(stateFile), PersistedState.class);
            if (state == null) {
                return;
            }
            if (state.warnings() != null) {
                warnings.addAll(state.warnings());
            }
            if (state.tickets() != null) {
                tickets.addAll(state.tickets());
            }
            if (state.polls() != null) {
                for (var poll : state.polls()) {
                    polls.put(poll.id(), poll);
                }
            }
            lastAnnouncedRelease = state.lastAnnouncedRelease() == null ? "" : state.lastAnnouncedRelease();
        } catch (IOException | RuntimeException exception) {
            LOGGER.warn("Failed to read Ignis state file {}: {}", stateFile, exception.getMessage());
        } finally {
            lock.writeLock().unlock();
        }
    }

    private void saveToDiskUnlocked() {
        try {
            var parent = stateFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            var snapshot = new PersistedState(List.copyOf(warnings), List.copyOf(tickets), List.copyOf(polls.values()), lastAnnouncedRelease);
            var tempFile = stateFile.resolveSibling(stateFile.getFileName() + ".tmp");
            Files.writeString(tempFile, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(snapshot));
            Files.move(tempFile, stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException exception) {
            LOGGER.warn("Failed to persist Ignis state to {}: {}", stateFile, exception.getMessage());
        }
    }

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
