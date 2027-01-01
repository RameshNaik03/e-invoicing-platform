package dev.rameshnaik.einvoice.persistence;

import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.FindingReport;
import dev.rameshnaik.einvoice.domain.InvoiceFormat;
import dev.rameshnaik.einvoice.domain.InvoiceSource;
import dev.rameshnaik.einvoice.domain.InvoiceStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * An invoice as saved. uploadedBy is null for invoices from before phase 3; the decided fields are null until a
 * decision. source tells whether a person confirmed AI-read values. problemCount is the real number of problems; it is
 * higher than the number of findings when only a part of them was kept, see FindingReport.
 */
public record StoredInvoice(UUID id, String number, String sellerName, String buyerName, LocalDate issueDate,
                            LocalDate dueDate, String currency, BigDecimal netTotal, BigDecimal vatTotal,
                            BigDecimal grossTotal, InvoiceStatus status, Instant uploadedAt,
                            List<Finding> findings, int problemCount, String uploadedBy, String decidedBy, Instant decidedAt,
                            String decisionComment, InvoiceSource source, InvoiceFormat invoiceFormat) {

    StoredInvoice with(FindingReport report) {
        return new StoredInvoice(id, number, sellerName, buyerName, issueDate, dueDate, currency, netTotal, vatTotal,
                grossTotal, status, uploadedAt, report.listed(), report.total(), uploadedBy, decidedBy, decidedAt,
                decisionComment, source, invoiceFormat);
    }
}
