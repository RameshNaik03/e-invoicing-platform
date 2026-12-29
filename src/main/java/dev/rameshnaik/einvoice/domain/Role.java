package dev.rameshnaik.einvoice.domain;

/** What a user may do inside their own company. A user can have several roles. */
public enum Role {
    /** Uploads invoices and views them. */
    UPLOADER,
    /** Approves or rejects invoices that someone else uploaded. */
    APPROVER,
    /** Manages the users of the company and reads its audit log. */
    ADMIN
}
