package dev.rameshnaik.einvoice.domain;

/** Where the invoice data came from. Approvers see it, because AI-read data deserves a closer look. */
public enum InvoiceSource {
    /** An XRechnung file in UBL or CII. */
    XML,
    /** A ZUGFeRD / Factur-X PDF with the invoice XML attached. */
    PDF_ATTACHMENT,
    /** A plain PDF, read by AI and checked and confirmed by the uploader. */
    AI_CONFIRMED
}
