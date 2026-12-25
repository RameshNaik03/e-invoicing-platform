package dev.rameshnaik.einvoice.domain;

import java.util.List;

/** After upload an invoice is READY_FOR_APPROVAL or NEEDS_REVIEW. An approver then makes it APPROVED or REJECTED. */
public enum InvoiceStatus {
    READY_FOR_APPROVAL, NEEDS_REVIEW, APPROVED, REJECTED;

    public boolean isDecided() {
        return this == APPROVED || this == REJECTED;
    }

    public static InvoiceStatus from(List<Finding> findings) {
        boolean hasError = findings.stream().anyMatch(f -> f.severity() == Finding.Severity.ERROR);
        return hasError ? NEEDS_REVIEW : READY_FOR_APPROVAL;
    }
}
