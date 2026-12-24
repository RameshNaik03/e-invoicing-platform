package dev.rameshnaik.einvoice.validation;

import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.Invoice;
import java.util.List;

/** One group of checks. To add a check, write a new rule and register it in InvoiceValidator. */
@FunctionalInterface
public interface InvoiceRule {
    List<Finding> check(Invoice invoice);
}
