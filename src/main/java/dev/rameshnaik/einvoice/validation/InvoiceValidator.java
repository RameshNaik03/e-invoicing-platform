package dev.rameshnaik.einvoice.validation;

import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.InvoiceSource;
import java.util.ArrayList;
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

    /** Checks an invoice that came from an e-invoice file. */
    public List<Finding> validate(Invoice invoice) {
        return validate(invoice, InvoiceSource.XML);
    }

    /**
     * Every e-invoice file must name its specification (BR-01). Values confirmed from a plain PDF have none, and
     * the person could not add one, so only that check is left out for them.
     */
    public List<Finding> validate(Invoice invoice, InvoiceSource source) {
        List<Finding> findings = new ArrayList<>();
        if (invoice.specificationId() == null && source != InvoiceSource.AI_CONFIRMED) {
            findings.add(Finding.error("BR-01", "Specification identifier is missing."));
        }
        rules.forEach(rule -> findings.addAll(rule.check(invoice)));
        return List.copyOf(findings);
    }
}
