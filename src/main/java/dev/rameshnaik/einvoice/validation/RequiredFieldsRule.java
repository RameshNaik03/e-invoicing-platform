package dev.rameshnaik.einvoice.validation;

import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.Invoice;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

class RequiredFieldsRule implements InvoiceRule {

    @Override
    public List<Finding> check(Invoice invoice) {
        List<Finding> findings = new ArrayList<>();
        require(findings, "BR-02", "Invoice number", invoice.number());
        require(findings, "BR-03", "Issue date", invoice.issueDate());
        require(findings, "BR-05", "Currency", invoice.currency());
        require(findings, "BR-06", "Seller name", invoice.sellerName());
        require(findings, "BR-07", "Buyer name", invoice.buyerName());
        require(findings, "BR-12", "Sum of all lines", invoice.totals().lineTotal());
        require(findings, "BR-13", "Total without VAT", invoice.totals().net());
        require(findings, "BR-14", "Total with VAT", invoice.totals().gross());
        require(findings, "BR-15", "Amount due", invoice.totals().amountDue());
        if (isXRechnung(invoice)) {
            require(findings, "BR-DE-15", "Buyer reference (for public buyers, the Leitweg-ID)", invoice.buyerReference());
        }
        if (invoice.lines().isEmpty()) {
            findings.add(Finding.error("BR-16", "The invoice has no lines."));
        }
        if (invoice.vatBreakdown().isEmpty()) {
            findings.add(Finding.error("BR-CO-18", "The VAT breakdown is missing."));
        }
        boolean mustPay = invoice.totals().amountDue() != null && invoice.totals().amountDue().signum() > 0;
        if (mustPay && invoice.dueDate() == null && invoice.paymentTerms() == null) {
            findings.add(Finding.error("BR-CO-25", "A due date or payment terms are required."));
        }
        return findings;
    }

    /** The BR-DE rules belong to XRechnung only, not to other EN 16931 invoices such as Factur-X. */
    private static boolean isXRechnung(Invoice invoice) {
        String id = invoice.specificationId();
        return id != null && id.toLowerCase(Locale.ROOT).contains("xrechnung");
    }

    private static void require(List<Finding> findings, String code, String label, Object value) {
        if (value == null) {
            findings.add(Finding.error(code, label + " is missing."));
        }
    }
}
