package dev.rameshnaik.einvoice.domain;

/** Everything the audit log records. The database accepts only these values. */
public enum AuditAction {
    INVOICE_UPLOADED, INVOICE_APPROVED, INVOICE_REJECTED, USER_CREATED, USER_DISABLED, LOGIN_FAILED,
    /** Someone asked the AI to explain the findings of an invoice. */
    INVOICE_EXPLAINED_BY_AI,
    /** A plain PDF was sent to the AI, which made a draft. The invoice exists only after a person confirms it. */
    PDF_READ_BY_AI,
    DRAFT_DISCARDED,
    /** An admin, or the RESET_ADMIN_* settings, gave a user a new password. */
    PASSWORD_RESET
}
