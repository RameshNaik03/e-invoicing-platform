package dev.rameshnaik.einvoice.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class LoginThrottleTest {

    /** A clock the test moves forward by hand. */
    private static final class TestClock extends Clock {
        private Instant now = Instant.parse("2026-12-25T10:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private final TestClock clock = new TestClock();
    private final LoginThrottle throttle = new LoginThrottle(clock);

    private void fail(String username, int times) {
        for (int i = 0; i < times; i++) {
            throttle.recordFailure(username);
        }
    }

    @Test
    void fourWrongPasswordsAreAllowedTheFifthBlocksForFifteenMinutes() {
        fail("anna", 4);
        assertEquals(Optional.empty(), throttle.blockedFor("anna"));

        fail("anna", 1);
        assertEquals(Optional.of(Duration.ofMinutes(15)), throttle.blockedFor("anna"));

        clock.advance(Duration.ofMinutes(14));
        assertEquals(Optional.of(Duration.ofMinutes(1)), throttle.blockedFor("anna"));

        clock.advance(Duration.ofMinutes(1));
        assertEquals(Optional.empty(), throttle.blockedFor("anna"), "after 15 minutes the user may try again");
    }

    @Test
    void afterTheBlockEndsTheCountStartsAgain() {
        fail("anna", 5);
        clock.advance(Duration.ofMinutes(15));
        fail("anna", 1);
        assertEquals(Optional.empty(), throttle.blockedFor("anna"));
    }

    @Test
    void failuresOlderThanTheWindowAreForgotten() {
        fail("anna", 4);
        clock.advance(Duration.ofMinutes(16));
        fail("anna", 1);
        assertEquals(Optional.empty(), throttle.blockedFor("anna"));
    }

    @Test
    void aSuccessfulLoginClearsTheCount() {
        fail("anna", 4);
        throttle.recordSuccess("anna");
        fail("anna", 4);
        assertEquals(Optional.empty(), throttle.blockedFor("anna"));
    }

    @Test
    void usernamesAreCountedSeparatelyButCaseDoesNotMatter() {
        fail("Anna", 3);
        fail("anna ", 2);
        assertTrue(throttle.blockedFor("anna").isPresent());
        assertEquals(Optional.empty(), throttle.blockedFor("ben"));
    }

    @Test
    void memoryStaysBoundedWhenSomeoneTriesManyUsernames() {
        for (int i = 0; i < LoginThrottle.MAX_TRACKED_USERNAMES + 50; i++) {
            throttle.recordFailure("made-up-" + i);
        }
        assertEquals(LoginThrottle.MAX_TRACKED_USERNAMES, throttle.trackedUsernames());
    }

    @Test
    void manyMadeUpUsernamesCannotWipeTheCountOfARealOne() {
        fail("admin", 4);
        for (int i = 0; i < LoginThrottle.MAX_TRACKED_USERNAMES + 50; i++) {
            throttle.recordFailure("made-up-" + i);
        }

        fail("admin", 1);

        assertTrue(throttle.blockedFor("admin").isPresent(), "the 4 earlier failures were not forgotten");
    }

    @Test
    void whileTheListIsFullOfRecentFailuresNewUsernamesAreRefusedUntilEntriesExpire() {
        for (int i = 0; i < LoginThrottle.MAX_TRACKED_USERNAMES; i++) {
            throttle.recordFailure("made-up-" + i);
        }
        Optional<LoginThrottle.Refusal> refused = throttle.refuse("new-name");
        assertTrue(refused.isPresent(), "guesses that cannot be counted are not allowed");
        assertEquals(false, refused.get().firstOfBlock(), "not written to the audit log");

        clock.advance(Duration.ofMinutes(16));

        assertEquals(Optional.empty(), throttle.blockedFor("new-name"));
        assertEquals(0, throttle.trackedUsernames(), "expired entries were cleared to make room");
    }

    @Test
    void onlyTheFirstRefusalOfABlockIsReportedForTheAuditLog() {
        fail("anna", 5);

        assertEquals(true, throttle.refuse("anna").orElseThrow().firstOfBlock());
        assertEquals(false, throttle.refuse("anna").orElseThrow().firstOfBlock());
        assertEquals(false, throttle.refuse("anna").orElseThrow().firstOfBlock());

        clock.advance(Duration.ofMinutes(15));
        fail("anna", 5);
        assertEquals(true, throttle.refuse("anna").orElseThrow().firstOfBlock(), "a new block is reported again");
    }

    @Test
    void theAuditLogKeepsAtMostAHundredCharactersOfATypedUsername() {
        assertEquals("anna", LoginFailureAuditor.actor("anna"));
        String stored = LoginFailureAuditor.actor("x".repeat(5000));
        assertEquals(LoginFailureAuditor.MAX_ACTOR_LENGTH + 1, stored.length());
        assertTrue(stored.endsWith("…"));
    }

    @Test
    void theMessageRoundsUpToWholeMinutes() {
        assertEquals("Too many failed logins. Try again in 15 minutes.",
                new LoginThrottledException(Duration.ofMinutes(15)).message());
        assertEquals("Too many failed logins. Try again in 1 minute.",
                new LoginThrottledException(Duration.ofSeconds(5)).message());
        assertEquals("Too many failed logins. Try again in 2 minutes.",
                new LoginThrottledException(Duration.ofSeconds(61)).message());
    }
}
