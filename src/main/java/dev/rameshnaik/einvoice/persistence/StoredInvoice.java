package dev.rameshnaik.einvoice.persistence;

import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.InvoiceStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record StoredInvoice(UUID id, String number, String sellerName, String buyerName, LocalDate issueDate,
                            LocalDate dueDate, String currency, BigDecimal netTotal, BigDecimal vatTotal,
                            BigDecimal grossTotal, InvoiceStatus status, Instant uploadedAt,
                            List<Finding> findings) {
}
