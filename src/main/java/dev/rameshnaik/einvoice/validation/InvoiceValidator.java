package dev.rameshnaik.einvoice.validation;

import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.Invoice;
import java.util.List;

/** Runs every rule and collects all problems, so the user can fix them in one go. */
public class InvoiceValidator {

    private final List<InvoiceRule> rules;

    public InvoiceValidator(List<InvoiceRule> rules) {
        this.rules = List.copyOf(rules);
    }

    public static InvoiceValidator withDefaultRules() {
        return new InvoiceValidator(List.of(
                new RequiredFieldsRule(), new LineAmountRule(), new VatRule(), new TotalsRule(), new DateRule()));
    }

    public List<Finding> validate(Invoice invoice) {
        return rules.stream().flatMap(rule -> rule.check(invoice).stream()).toList();
    }
}
