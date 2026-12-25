package dev.rameshnaik.einvoice.domain;

/** A request that the rules do not allow. The reason decides the HTTP answer; the message is shown to the user. */
public class ActionRefusedException extends RuntimeException {

    public enum Reason {
        /** Something in the request is missing or wrong (400). */
        INVALID_INPUT,
        /** The user may not do this, for example the four-eyes rule (403). */
        FORBIDDEN,
        /** The invoice or user does not exist (404). */
        NOT_FOUND,
        /** The current state does not allow it, for example an invoice that was already decided (409). */
        CONFLICT
    }

    private final Reason reason;

    public ActionRefusedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
