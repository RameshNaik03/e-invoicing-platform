package dev.rameshnaik.einvoice.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Slows down password guessing: after {@link #MAX_FAILURES} wrong passwords for one username within
 * {@link #WINDOW}, that username is blocked for {@link #WINDOW}, even with the right password. It counts per
 * username, not per address, because an address behind a proxy is easy to fake. Unknown usernames are counted
 * the same way, so the answer never shows which accounts exist.
 * <p>
 * At most {@link #MAX_TRACKED_USERNAMES} usernames are remembered. A username with recent failures is never
 * forgotten early, so nobody can wipe a count by trying thousands of made-up names. When the list is full of
 * such names (only during an attack), usernames not on it are refused until entries expire.
 * <p>
 * The counts live in memory: they reset when the app restarts and are not shared between several instances.
 */
public class LoginThrottle {

    public static final int MAX_FAILURES = 5;
    public static final Duration WINDOW = Duration.ofMinutes(15);
    static final int MAX_TRACKED_USERNAMES = 10_000;

    /** What a refusal is: a block of this username, or a full list. Only the first refusal of a block is audited. */
    public record Refusal(Duration retryAfter, boolean firstOfBlock) {
    }

    private record Failures(int count, Instant firstAt, Instant blockedUntil, boolean refusalReported) {
    }

    private final Clock clock;
    private final Map<String, Failures> failures = new HashMap<>();

    public LoginThrottle(Clock clock) {
        this.clock = clock;
    }

    /** How long this username must still wait, or empty if it may try to log in now. */
    public synchronized Optional<Duration> blockedFor(String username) {
        return refusal(username, false).map(refusal -> refusal.retryAfter());
    }

    /**
     * Like {@link #blockedFor}, and marks the refusal as reported, so that a long series of attempts against a
     * blocked username leaves one audit entry per block instead of one per attempt.
     */
    public synchronized Optional<Refusal> refuse(String username) {
        return refusal(username, true);
    }

    private Optional<Refusal> refusal(String username, boolean report) {
        String key = key(username);
        Instant now = clock.instant();
        Failures entry = failures.get(key);
        if (entry == null) {
            if (isFull(now)) {
                // Not tracked and no room: refuse rather than allow guesses that could not be counted.
                return Optional.of(new Refusal(WINDOW, false));
            }
            return Optional.empty();
        }
        if (entry.blockedUntil() == null || !now.isBefore(entry.blockedUntil())) {
            return Optional.empty();
        }
        boolean first = !entry.refusalReported();
        if (report && first) {
            failures.put(key, new Failures(entry.count(), entry.firstAt(), entry.blockedUntil(), true));
        }
        return Optional.of(new Refusal(Duration.between(now, entry.blockedUntil()), first));
    }

    public synchronized void recordFailure(String username) {
        String key = key(username);
        Instant now = clock.instant();
        Failures entry = failures.get(key);
        if (entry == null || expired(entry, now)) {
            if (entry == null && isFull(now)) {
                return; // refusal() already refuses such names while the list is full
            }
            entry = new Failures(0, now, null, false);
        }
        int count = entry.count() + 1;
        failures.put(key, new Failures(count, entry.firstAt(), count >= MAX_FAILURES ? now.plus(WINDOW) : null,
                false));
    }

    public synchronized void recordSuccess(String username) {
        failures.remove(key(username));
    }

    synchronized int trackedUsernames() {
        return failures.size();
    }

    /** Full means full of entries that still matter. Expired ones are removed first. */
    private boolean isFull(Instant now) {
        if (failures.size() < MAX_TRACKED_USERNAMES) {
            return false;
        }
        failures.values().removeIf(entry -> expired(entry, now));
        return failures.size() >= MAX_TRACKED_USERNAMES;
    }

    private static boolean expired(Failures entry, Instant now) {
        if (entry.blockedUntil() != null) {
            return !now.isBefore(entry.blockedUntil());
        }
        return now.isAfter(entry.firstAt().plus(WINDOW));
    }

    private static String key(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }
}
