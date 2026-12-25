package dev.rameshnaik.einvoice.ai;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import java.util.List;

/**
 * Invoice values as plain text, in two roles: what the AI read from a plain PDF (its structured output), and what
 * the person confirmed in the form. Text keeps exactly what was typed or read, so a wrong value can be shown and
 * corrected instead of being lost while parsing. InvoiceDataConverter turns confirmed values into an Invoice.
 * An empty string means "not on the invoice".
 */
public record InvoiceData(
        @JsonPropertyDescription("The invoice number exactly as printed.") String number,
        @JsonPropertyDescription("Issue date as YYYY-MM-DD.") String issueDate,
        @JsonPropertyDescription("Due date as YYYY-MM-DD, or empty if none is printed.") String dueDate,
        @JsonPropertyDescription("Payment terms as printed, for example 'Payable within 30 days', or empty.")
        String paymentTerms,
        @JsonPropertyDescription("Three-letter ISO currency code, for example EUR.") String currency,
        @JsonPropertyDescription("The buyer's reference or order number (Leitweg-ID, PO number), or empty.")
        String buyerReference,
        @JsonPropertyDescription("Legal name of the seller.") String sellerName,
        @JsonPropertyDescription("Seller VAT ID (for example DE123456789), or empty.") String sellerTaxId,
        @JsonPropertyDescription("Legal name of the buyer.") String buyerName,
        @JsonPropertyDescription("Every invoice line, in printed order.") List<Line> lines,
        @JsonPropertyDescription("One entry per VAT rate.") List<Vat> vatBreakdown,
        Totals totals,
        @JsonPropertyDescription("Short notes for the person checking: values that were hard to read, missing, or "
                + "that you were unsure about. Empty if everything was clear.") String notes) {

    /** Amounts are plain decimals with a dot and no thousands separator, for example 1190.00. */
    public record Line(
            @JsonPropertyDescription("Line number as printed, or the position starting at 1.") String id,
            @JsonPropertyDescription("Name or description of the item.") String itemName,
            @JsonPropertyDescription("Quantity, for example 4.") String quantity,
            @JsonPropertyDescription("Price per unit without VAT, for example 250.00.") String unitPrice,
            @JsonPropertyDescription("Line amount without VAT, for example 1000.00.") String netAmount) {
    }

    public record Vat(
            @JsonPropertyDescription("VAT category code: S for standard, Z zero, E exempt, AE reverse charge.")
            String category,
            @JsonPropertyDescription("VAT rate in percent, for example 19.") String rate,
            @JsonPropertyDescription("Amount the rate applies to, for example 1000.00.") String taxableAmount,
            @JsonPropertyDescription("VAT amount for this rate, for example 190.00.") String taxAmount) {
    }

    public record Totals(
            @JsonPropertyDescription("Sum of all line amounts.") String lineTotal,
            @JsonPropertyDescription("Discounts on the whole invoice, or empty.") String allowances,
            @JsonPropertyDescription("Extra charges on the whole invoice, or empty.") String charges,
            @JsonPropertyDescription("Total without VAT.") String net,
            @JsonPropertyDescription("Total VAT.") String vat,
            @JsonPropertyDescription("Total with VAT.") String gross,
            @JsonPropertyDescription("Amount already paid, or empty.") String prepaid,
            @JsonPropertyDescription("Amount still to pay.") String amountDue) {
    }
}
