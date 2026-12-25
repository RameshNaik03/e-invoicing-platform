package dev.rameshnaik.einvoice.domain;

/** What a user may do. A user can have several roles. */
public enum Role {
    /** Uploads invoices and views them. */
    UPLOADER,
    /** Approves or rejects invoices that someone else uploaded. */
    APPROVER,
    /** Manages users and reads the whole audit log. */
    ADMIN
}
