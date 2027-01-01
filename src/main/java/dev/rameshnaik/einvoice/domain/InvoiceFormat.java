package dev.rameshnaik.einvoice.domain;

import java.util.Locale;

/** The e-invoice format identified from the invoice content. UNKNOWN is reserved for invoices predating V8. */
public enum InvoiceFormat {
    XRECHNUNG, ZUGFERD, OTHER, UNKNOWN;

    public static InvoiceFormat of(String specificationId) {
        if (specificationId == null || specificationId.isBlank()) {
            return OTHER;
        }
        String id = specificationId.toLowerCase(Locale.ROOT);
        if (id.contains("xrechnung")) {
            return XRECHNUNG;
        }
        if (id.contains("zugferd") || id.contains("factur-x")) {
            return ZUGFERD;
        }
        return OTHER;
    }

    public static InvoiceFormat of(String specificationId, InvoiceSource source) {
        return source == InvoiceSource.PDF_ATTACHMENT ? ZUGFERD : of(specificationId);
    }
}
