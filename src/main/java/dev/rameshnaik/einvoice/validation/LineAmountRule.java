package dev.rameshnaik.einvoice.validation;

import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.Invoice.InvoiceLine;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** Checks quantity x price - discounts + charges for every line. */
class LineAmountRule implements InvoiceRule {

    @Override
    public List<Finding> check(Invoice invoice) {
        List<Finding> findings = new ArrayList<>();
        for (InvoiceLine line : invoice.lines()) {
            if (!Amounts.allPresent(line.quantity(), line.unitPrice(), line.netAmount())) {
                findings.add(Finding.error("LINE-01",
                        "Line " + line.id() + " needs a quantity, a price and a net amount."));
                continue;
            }
            if (line.baseQuantity().signum() <= 0) {
                findings.add(Finding.error("LINE-02", "Line " + line.id() + " has an invalid price base quantity."));
                continue;
            }
            BigDecimal expected = Amounts.round(line.quantity().multiply(line.unitPrice())
                    .divide(line.baseQuantity(), 10, RoundingMode.HALF_UP)
                    .subtract(line.allowances()).add(line.charges()));
            if (!Amounts.withinOneCent(expected, line.netAmount())) {
                findings.add(Finding.error("LINE-03", "Line " + line.id() + " should be "
                        + expected.toPlainString() + ", but the invoice says " + line.netAmount().toPlainString() + ".",
                        expected, line.netAmount()));
            }
        }
        return findings;
    }
}
