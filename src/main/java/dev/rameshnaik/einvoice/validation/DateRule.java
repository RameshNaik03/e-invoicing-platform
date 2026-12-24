package dev.rameshnaik.einvoice.validation;

import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.Invoice;
import java.time.LocalDate;
import java.util.List;

/** Checks that the due date is not before the issue date. Missing dates are left to RequiredFieldsRule. */
class DateRule implements InvoiceRule {

    @Override
    public List<Finding> check(Invoice invoice) {
        LocalDate issued = invoice.issueDate();
        LocalDate due = invoice.dueDate();
        if (issued == null || due == null || !due.isBefore(issued)) {
            return List.of();
        }
        return List.of(Finding.error("DATE-01", "The due date " + due
                + " is before the issue date " + issued + "."));
    }
}
