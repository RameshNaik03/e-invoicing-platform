package dev.rameshnaik.einvoice.domain;

import java.util.List;

public enum InvoiceStatus {
    READY_FOR_APPROVAL, NEEDS_REVIEW;

    public static InvoiceStatus from(List<Finding> findings) {
        boolean hasError = findings.stream().anyMatch(f -> f.severity() == Finding.Severity.ERROR);
        return hasError ? NEEDS_REVIEW : READY_FOR_APPROVAL;
    }
}
