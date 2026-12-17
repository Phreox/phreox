package talk.phreox.bot.automation;

import talk.phreox.bot.event.EventBus;
import talk.phreox.bot.event.MessageCreateEvent;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Configurable automated moderation guard providing sliding-window spam/flood detection
 * and external invite link filtering with a configurable domain allowlist.
 */
public final class AutoMod {

    public enum Rule {
        SPAM_FLOOD,
        EXTERNAL_INVITE
    }

    public record Violation(
            Rule rule,
            String spaceId,
            String channelId,
            String userId,
            String messageId,
            String detail
    ) {
    }

    private static final Pattern INVITE_URL = Pattern.compile(
            "(?:https?://)?([a-z0-9.-]+\\.[a-z]{2,})(/\\S*)?",
            Pattern.CASE_INSENSITIVE
    );

    private static final Set<String> KNOWN_INVITE_HOSTS = Set.of(
            "discord.gg",
            "discord.com",
            "discordapp.com",
            "dsc.gg",
            "t.me",
            "telegram.me",
            "guilded.gg",
            "revolt.chat",
            "rvlt.gg",
            "chat.whatsapp.com",
            "matrix.to"
    );

    private final int maxMessagesInWindow;
    private final Duration spamWindow;
    private final boolean blockExternalInvites;
    private final Set<String> allowedDomains;
    private final BiPredicate<String, String> exemptUser;
    private final Consumer<Violation> violationHandler;
    private final Clock clock;
    private final Map<String, Deque<Instant>> messageWindows = new ConcurrentHashMap<>();

    private AutoMod(
            int maxMessagesInWindow,
            Duration spamWindow,
            boolean blockExternalInvites,
            Set<String> allowedDomains,
            BiPredicate<String, String> exemptUser,
            Consumer<Violation> violationHandler,
            Clock clock
    ) {
        this.maxMessagesInWindow = maxMessagesInWindow;
        this.spamWindow = spamWindow;
        this.blockExternalInvites = blockExternalInvites;
        this.allowedDomains = Set.copyOf(allowedDomains);
        this.exemptUser = exemptUser;
        this.violationHandler = violationHandler;
        this.clock = clock;
    }

    public static Builder builder() {
        return new Builder();
    }

    public Runnable attach(EventBus bus) {
        return bus.subscribe(MessageCreateEvent.class, this::inspect);
    }

    public void inspect(MessageCreateEvent event) {
        if (event == null) {
            return;
        }
        var violation = evaluate(event.spaceId(), event.channelId(), event.senderId(), event.messageId(), event.content());
        if (violation.isPresent() && violationHandler != null) {
            violationHandler.accept(violation.get());
        }
    }

    public Optional<Violation> evaluate(String spaceId, String channelId, String userId, String messageId, String content) {
        if (exemptUser.test(spaceId, userId)) {
            return Optional.empty();
        }

        if (blockExternalInvites) {
            var badInvite = findExternalInvite(content);
            if (badInvite.isPresent()) {
                return Optional.of(new Violation(
                        Rule.EXTERNAL_INVITE,
                        spaceId,
                        channelId,
                        userId,
                        messageId,
                        "Blocked external invite link: " + badInvite.get()
                ));
            }
        }

        if (maxMessagesInWindow > 0 && spamWindow != null && !spamWindow.isZero()) {
            if (recordAndCheckFlood(spaceId, userId)) {
                return Optional.of(new Violation(
                        Rule.SPAM_FLOOD,
                        spaceId,
                        channelId,
                        userId,
                        messageId,
                        "Exceeded " + maxMessagesInWindow + " messages within " + spamWindow.toSeconds() + "s"
                ));
            }
        }

        return Optional.empty();
    }

    private boolean recordAndCheckFlood(String spaceId, String userId) {
        var now = clock.instant();
        var cutoff = now.minus(spamWindow);
        var key = spaceId + "|" + userId;
        var window = messageWindows.computeIfAbsent(key, ignored -> new ArrayDeque<>());

        synchronized (window) {
            while (!window.isEmpty() && window.peekFirst().isBefore(cutoff)) {
                window.pollFirst();
            }
            window.addLast(now);
            return window.size() > maxMessagesInWindow;
        }
    }

    private Optional<String> findExternalInvite(String content) {
        if (content == null || content.isBlank()) {
            return Optional.empty();
        }

        var matcher = INVITE_URL.matcher(content);
        while (matcher.find()) {
            var host = normalizeHost(matcher.group(1));
            var path = matcher.group(2) == null ? "" : matcher.group(2).toLowerCase(Locale.ROOT);

            if (isAllowedDomain(host)) {
                continue;
            }
            if (isInviteLink(host, path)) {
                return Optional.of(matcher.group(0));
            }
        }

        return Optional.empty();
    }

    private boolean isAllowedDomain(String host) {
        for (var allowed : allowedDomains) {
            if (host.equals(allowed) || host.endsWith("." + allowed)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isInviteLink(String host, String path) {
        if (host.equals("discord.gg") || host.equals("dsc.gg") || host.equals("rvlt.gg") || host.equals("guilded.gg") || host.equals("chat.whatsapp.com")) {
            return !path.isEmpty() && !path.equals("/");
        }
        if (host.equals("t.me") || host.equals("telegram.me")) {
            return path.startsWith("/+") || path.startsWith("/joinchat/") || path.length() > 1;
        }
        if (KNOWN_INVITE_HOSTS.contains(host)) {
            return path.contains("/invite/") || path.startsWith("/#/");
        }
        return path.contains("/invite/");
    }

    private static String normalizeHost(String host) {
        var lower = host.toLowerCase(Locale.ROOT).strip();
        if (lower.startsWith("www.")) {
            return lower.substring(4);
        }
        return lower;
    }

    public static final class Builder {

        private int maxMessagesInWindow = 5;
        private Duration spamWindow = Duration.ofSeconds(5);
        private boolean blockExternalInvites = true;
        private final Set<String> allowedDomains = new HashSet<>(Set.of("phreox.talk", "phreox.com"));
        private BiPredicate<String, String> exemptUser = (spaceId, userId) -> false;
        private Consumer<Violation> violationHandler;
        private Clock clock = Clock.systemUTC();

        public Builder spamThreshold(int maxMessages, Duration window) {
            this.maxMessagesInWindow = maxMessages;
            this.spamWindow = window;
            return this;
        }

        public Builder disableSpamDetection() {
            this.maxMessagesInWindow = 0;
            this.spamWindow = Duration.ZERO;
            return this;
        }

        public Builder blockExternalInvites(boolean enabled) {
            this.blockExternalInvites = enabled;
            return this;
        }

        public Builder allowedInviteDomains(Collection<String> domains) {
            this.allowedDomains.clear();
            if (domains != null) {
                for (var domain : domains) {
                    if (domain != null && !domain.isBlank()) {
                        this.allowedDomains.add(normalizeHost(domain));
                    }
                }
            }
            return this;
        }

        public Builder allowInviteDomain(String domain) {
            if (domain != null && !domain.isBlank()) {
                this.allowedDomains.add(normalizeHost(domain));
            }
            return this;
        }

        public Builder exemptUsers(BiPredicate<String, String> exemptUser) {
            if (exemptUser != null) {
                this.exemptUser = exemptUser;
            }
            return this;
        }

        public Builder onViolation(Consumer<Violation> handler) {
            this.violationHandler = handler;
            return this;
        }

        public Builder clock(Clock clock) {
            if (clock != null) {
                this.clock = clock;
            }
            return this;
        }

        public AutoMod build() {
            return new AutoMod(maxMessagesInWindow, spamWindow, blockExternalInvites, allowedDomains, exemptUser, violationHandler, clock);
        }
    }
}
