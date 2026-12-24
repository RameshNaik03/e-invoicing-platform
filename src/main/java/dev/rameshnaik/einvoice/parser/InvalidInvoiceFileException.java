package dev.rameshnaik.einvoice.parser;

/** The file cannot be read as an invoice at all. */
public class InvalidInvoiceFileException extends RuntimeException {
    public InvalidInvoiceFileException(String message) {
        super(message);
    }
}
