package dev.rameshnaik.einvoice.validation;

import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.Invoice.VatBreakdown;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Checks taxable amount x rate for every VAT rate, then the VAT total. */
class VatRule implements InvoiceRule {

    @Override
    public List<Finding> check(Invoice invoice) {
        List<Finding> findings = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        for (VatBreakdown vat : invoice.vatBreakdown()) {
            if (!Amounts.allPresent(vat.taxableAmount(), vat.taxAmount())) {
                findings.add(Finding.error("VAT-01", "A VAT breakdown entry has no taxable amount or VAT amount."));
                return findings;
            }
            if (vat.rate() == null) {
                // Possible in a confirmed AI draft or an XML file without a rate: a finding, never a crash.
                findings.add(Finding.error("VAT-02", "A VAT breakdown entry has no rate."));
                return findings;
            }
            BigDecimal expected = Amounts.round(vat.taxableAmount().multiply(vat.rate()).movePointLeft(2));
            if (!Amounts.withinOneCent(expected, vat.taxAmount())) {
                findings.add(Finding.error("BR-CO-17", "VAT at " + vat.rate().stripTrailingZeros().toPlainString()
                        + "% should be " + expected.toPlainString() + ", but the invoice says "
                        + vat.taxAmount().toPlainString() + ".", expected, vat.taxAmount()));
            }
            sum = sum.add(vat.taxAmount());
        }
        BigDecimal total = invoice.totals().vat();
        if (!invoice.vatBreakdown().isEmpty() && total != null && !Amounts.same(sum, total)) {
            findings.add(Finding.error("BR-CO-14", "The VAT amounts add up to " + sum.toPlainString()
                    + ", but the VAT total is " + total.toPlainString() + ".", sum, total));
        }
        return findings;
    }
}
