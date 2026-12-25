package dev.rameshnaik.einvoice.parser;

/** A readable PDF with no invoice XML inside: a plain PDF invoice. Only these may be read with AI. */
public class PdfWithoutInvoiceDataException extends InvalidInvoiceFileException {
    public PdfWithoutInvoiceDataException(String message) {
        super(message);
    }
}
