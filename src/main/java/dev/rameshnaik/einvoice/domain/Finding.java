package dev.rameshnaik.einvoice.domain;

import java.math.BigDecimal;

/**
 * One problem found in an invoice. Codes starting with BR come from EN 16931 or XRechnung. expected and actual are
 * set only when a rule compared two amounts: what should be there and what the invoice says. They are null for all
 * other problems, and for findings saved before the two amounts were kept.
 */
public record Finding(String code, Severity severity, String message, BigDecimal expected, BigDecimal actual) {

    public enum Severity { ERROR, WARNING }

    public static Finding error(String code, String message) {
        return new Finding(code, Severity.ERROR, message, null, null);
    }

    public static Finding error(String code, String message, BigDecimal expected, BigDecimal actual) {
        return new Finding(code, Severity.ERROR, message, expected, actual);
    }

    public static Finding warning(String code, String message) {
        return new Finding(code, Severity.WARNING, message, null, null);
    }
}
