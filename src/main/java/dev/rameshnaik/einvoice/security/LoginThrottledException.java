package dev.rameshnaik.einvoice.security;

import java.time.Duration;
import org.springframework.security.core.AuthenticationException;

/** Thrown instead of checking the password while a username is blocked after too many wrong passwords. */
public class LoginThrottledException extends AuthenticationException {

    private final Duration retryAfter;
    private final boolean audit;

    public LoginThrottledException(Duration retryAfter) {
        this(retryAfter, true);
    }

    /** audit false: an attempt during a block that is already in the audit log, so no new row is written. */
    public LoginThrottledException(Duration retryAfter, boolean audit) {
        super("Too many failed logins");
        this.retryAfter = retryAfter;
        this.audit = audit;
    }

    public boolean audit() {
        return audit;
    }

    public Duration retryAfter() {
        return retryAfter;
    }

    /** Whole minutes, rounded up, so the user never comes back too early. */
    public String message() {
        long minutes = Math.max(1, (retryAfter.toSeconds() + 59) / 60);
        return "Too many failed logins. Try again in " + minutes + (minutes == 1 ? " minute." : " minutes.");
    }
}
