package dev.rameshnaik.einvoice.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * An invoice as read from the file. Fields are null when the file does not contain them:
 * the parser only reads, and the validation rules decide what is wrong.
 * specificationId names the standard the file follows, for example XRechnung 3.0 or a Factur-X profile.
 * Money is always BigDecimal, because double cannot represent values such as 0.10 exactly.
 */
public record Invoice(
        String specificationId,
        String number,
        LocalDate issueDate,
        LocalDate dueDate,
        String paymentTerms,
        String currency,
        String buyerReference,
        String sellerName,
        String sellerTaxId,
        String buyerName,
        List<InvoiceLine> lines,
        List<VatBreakdown> vatBreakdown,
        Totals totals) {

    public Invoice {
        lines = List.copyOf(lines);
        vatBreakdown = List.copyOf(vatBreakdown);
    }

    /** One row of the invoice. baseQuantity is how many units the price is for, usually 1. */
    public record InvoiceLine(String id, String itemName, BigDecimal quantity, BigDecimal unitPrice,
                              BigDecimal baseQuantity, BigDecimal allowances, BigDecimal charges,
                              BigDecimal netAmount) {
    }

    /** VAT for one tax rate, for example 19% on 1000.00 = 190.00. */
    public record VatBreakdown(String category, BigDecimal rate, BigDecimal taxableAmount, BigDecimal taxAmount) {
    }

    public record Totals(BigDecimal lineTotal, BigDecimal allowances, BigDecimal charges, BigDecimal net,
                         BigDecimal vat, BigDecimal gross, BigDecimal prepaid, BigDecimal rounding,
                         BigDecimal amountDue) {
    }
}
