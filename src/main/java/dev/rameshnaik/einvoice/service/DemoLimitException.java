package dev.rameshnaik.einvoice.service;

import java.time.Duration;

/** The demo has created as many sample invoices as it may in one hour. */
public class DemoLimitException extends RuntimeException {

    private final Duration retryAfter;

    public DemoLimitException(int limit, Duration retryAfter) {
        super("The demo can create " + limit + " sample invoices per hour, for all visitors together. Try again in "
                + minutes(retryAfter) + ". You can still open the existing invoices.");
        this.retryAfter = retryAfter;
    }

    public Duration retryAfter() {
        return retryAfter;
    }

    /** Rounded up, so the message never promises too early a time. */
    private static String minutes(Duration duration) {
        long minutes = Math.max(1, (duration.toSeconds() + 59) / 60);
        return minutes == 1 ? "1 minute" : minutes + " minutes";
    }
}
