package dev.rameshnaik.einvoice.validation;

import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.Invoice.InvoiceLine;
import dev.rameshnaik.einvoice.domain.Invoice.Totals;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Checks that lines, discounts, VAT and payments lead to the stated totals. */
class TotalsRule implements InvoiceRule {

    @Override
    public List<Finding> check(Invoice invoice) {
        List<Finding> findings = new ArrayList<>();
        Totals t = invoice.totals();

        if (invoice.lines().stream().allMatch(line -> line.netAmount() != null)) {
            BigDecimal lineSum = invoice.lines().stream().map(InvoiceLine::netAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            compare(findings, "BR-CO-10", "Sum of all lines", lineSum, t.lineTotal());
        }
        if (Amounts.allPresent(t.lineTotal())) {
            compare(findings, "BR-CO-13", "Total without VAT",
                    t.lineTotal().subtract(t.allowances()).add(t.charges()), t.net());
        }
        if (Amounts.allPresent(t.net())) {
            BigDecimal vat = t.vat() == null ? BigDecimal.ZERO : t.vat();
            compare(findings, "BR-CO-15", "Total with VAT", t.net().add(vat), t.gross());
        }
        if (Amounts.allPresent(t.gross())) {
            compare(findings, "BR-CO-16", "Amount due",
                    t.gross().subtract(t.prepaid()).add(t.rounding()), t.amountDue());
        }
        return findings;
    }

    private static void compare(List<Finding> findings, String code, String label,
                                BigDecimal expected, BigDecimal actual) {
        if (actual != null && !Amounts.same(expected, actual)) {
            findings.add(Finding.error(code, label + " should be " + expected.toPlainString()
                    + ", but the invoice says " + actual.toPlainString() + ".", expected, actual));
        }
    }
}
