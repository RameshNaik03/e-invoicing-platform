package dev.rameshnaik.einvoice.ai;

/** The AI could not help this time: switched off, not reachable, or no usable answer. Shown to the user as is. */
public class AiUnavailableException extends RuntimeException {

    public AiUnavailableException(String message) {
        super(message);
    }

    public AiUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
