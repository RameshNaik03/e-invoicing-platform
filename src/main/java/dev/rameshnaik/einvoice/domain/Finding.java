package dev.rameshnaik.einvoice.domain;

/** One problem found in an invoice. Codes starting with BR come from EN 16931 or XRechnung. */
public record Finding(String code, Severity severity, String message) {

    public enum Severity { ERROR, WARNING }

    public static Finding error(String code, String message) {
        return new Finding(code, Severity.ERROR, message);
    }

    public static Finding warning(String code, String message) {
        return new Finding(code, Severity.WARNING, message);
    }
}
