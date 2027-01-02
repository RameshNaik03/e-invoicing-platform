package dev.rameshnaik.einvoice.domain;

/** Which invoices of the own company a list shows. The database filters, so no invoice is missed however many there are. */
public enum InvoiceView {
    ALL,
    /** Not decided yet, whoever uploaded it. */
    OPEN,
    /** Not decided yet, and the user may decide: they are an approver and did not upload it. See ApprovalPolicy. */
    WAITING,
    /** At least one problem was found, decided or not. */
    PROBLEMS,
    APPROVED,
    REJECTED
}
