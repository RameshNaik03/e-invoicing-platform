package dev.rameshnaik.einvoice.service;

import dev.rameshnaik.einvoice.ai.InvoiceData;
import dev.rameshnaik.einvoice.domain.ActionRefusedException;
import dev.rameshnaik.einvoice.domain.ActionRefusedException.Reason;
import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.Invoice.InvoiceLine;
import dev.rameshnaik.einvoice.domain.Invoice.Totals;
import dev.rameshnaik.einvoice.domain.Invoice.VatBreakdown;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Turns the values a person confirmed into an Invoice, the same object the XML readers make. It only converts:
 * it never fixes a value, so the normal rules still find every mistake. Unclear input is refused with a message
 * that names the field.
 */
public final class InvoiceDataConverter {

    static final int MAX_LINES = 500;
    static final int MAX_TEXT = 500;

    private InvoiceDataConverter() {
    }

    public static Invoice toInvoice(InvoiceData data) {
        if (data == null) {
            throw invalid("The invoice values are missing.");
        }
        List<InvoiceData.Line> lines = data.lines() == null ? List.of() : data.lines();
        List<InvoiceData.Vat> vats = data.vatBreakdown() == null ? List.of() : data.vatBreakdown();
        if (lines.size() > MAX_LINES || vats.size() > MAX_LINES) {
            throw invalid("An invoice can have at most " + MAX_LINES + " lines.");
        }
        String currency = text(data.currency(), "Currency");
        if (currency != null && !currency.matches("[A-Z]{3}")) {
            throw invalid("Currency must be a three-letter code such as EUR, not '" + currency + "'.");
        }

        List<InvoiceLine> invoiceLines = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            InvoiceData.Line line = Objects.requireNonNullElse(lines.get(i), new InvoiceData.Line("", "", "", "", ""));
            String label = "Line " + (i + 1);
            String id = text(line.id(), label + " number");
            invoiceLines.add(new InvoiceLine(id == null ? String.valueOf(i + 1) : id, text(line.itemName(), label + " item"),
                    amount(line.quantity(), label + " quantity"), amount(line.unitPrice(), label + " unit price"),
                    BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO, amount(line.netAmount(), label + " amount")));
        }
        List<VatBreakdown> vatBreakdown = new ArrayList<>();
        for (int i = 0; i < vats.size(); i++) {
            InvoiceData.Vat vat = Objects.requireNonNullElse(vats.get(i), new InvoiceData.Vat("", "", "", ""));
            String label = "VAT row " + (i + 1);
            vatBreakdown.add(new VatBreakdown(text(vat.category(), label + " category"), amount(vat.rate(), label + " rate"),
                    amount(vat.taxableAmount(), label + " taxable amount"), amount(vat.taxAmount(), label + " VAT amount")));
        }
        InvoiceData.Totals t = data.totals() == null ? new InvoiceData.Totals("", "", "", "", "", "", "", "") : data.totals();
        Totals totals = new Totals(amount(t.lineTotal(), "Sum of lines"), orZero(amount(t.allowances(), "Discounts")),
                orZero(amount(t.charges(), "Charges")), amount(t.net(), "Total without VAT"), amount(t.vat(), "VAT total"),
                amount(t.gross(), "Total with VAT"), orZero(amount(t.prepaid(), "Already paid")), BigDecimal.ZERO,
                amount(t.amountDue(), "Amount due"));

        // A plain PDF names no standard, so there is no specification identifier.
        return new Invoice(null, text(data.number(), "Invoice number"), date(data.issueDate(), "Issue date"),
                date(data.dueDate(), "Due date"), text(data.paymentTerms(), "Payment terms"), currency,
                text(data.buyerReference(), "Buyer reference"), text(data.sellerName(), "Seller"),
                text(data.sellerTaxId(), "Seller VAT ID"), text(data.buyerName(), "Buyer"), invoiceLines, vatBreakdown,
                totals);
    }

    /**
     * Which values the person changed compared with what the AI read, by field name. Spaces at the ends do not
     * count as a change. Used for the audit log, so it shows how much the AI got right.
     */
    public static List<String> changedFields(InvoiceData read, InvoiceData confirmed) {
        Map<String, String> before = flatten(read);
        Map<String, String> after = flatten(confirmed);
        List<String> changed = new ArrayList<>();
        for (String key : after.keySet()) {
            if (!before.getOrDefault(key, "").equals(after.get(key))) {
                changed.add(key);
            }
        }
        for (String key : before.keySet()) {
            if (!after.containsKey(key) && !before.get(key).isEmpty()) {
                changed.add(key);
            }
        }
        return changed;
    }

    private static Map<String, String> flatten(InvoiceData data) {
        Map<String, String> values = new LinkedHashMap<>();
        if (data == null) {
            return values;
        }
        values.put("number", clean(data.number()));
        values.put("issueDate", clean(data.issueDate()));
        values.put("dueDate", clean(data.dueDate()));
        values.put("paymentTerms", clean(data.paymentTerms()));
        values.put("currency", clean(data.currency()));
        values.put("buyerReference", clean(data.buyerReference()));
        values.put("sellerName", clean(data.sellerName()));
        values.put("sellerTaxId", clean(data.sellerTaxId()));
        values.put("buyerName", clean(data.buyerName()));
        List<InvoiceData.Line> lines = data.lines() == null ? List.of() : data.lines();
        for (int i = 0; i < lines.size(); i++) {
            InvoiceData.Line line = lines.get(i);
            if (line == null) {
                continue;
            }
            String p = "lines[" + (i + 1) + "].";
            values.put(p + "id", clean(line.id()));
            values.put(p + "itemName", clean(line.itemName()));
            values.put(p + "quantity", clean(line.quantity()));
            values.put(p + "unitPrice", clean(line.unitPrice()));
            values.put(p + "netAmount", clean(line.netAmount()));
        }
        List<InvoiceData.Vat> vats = data.vatBreakdown() == null ? List.of() : data.vatBreakdown();
        for (int i = 0; i < vats.size(); i++) {
            InvoiceData.Vat vat = vats.get(i);
            if (vat == null) {
                continue;
            }
            String p = "vat[" + (i + 1) + "].";
            values.put(p + "category", clean(vat.category()));
            values.put(p + "rate", clean(vat.rate()));
            values.put(p + "taxableAmount", clean(vat.taxableAmount()));
            values.put(p + "taxAmount", clean(vat.taxAmount()));
        }
        InvoiceData.Totals t = data.totals();
        if (t != null) {
            values.put("totals.lineTotal", clean(t.lineTotal()));
            values.put("totals.allowances", clean(t.allowances()));
            values.put("totals.charges", clean(t.charges()));
            values.put("totals.net", clean(t.net()));
            values.put("totals.vat", clean(t.vat()));
            values.put("totals.gross", clean(t.gross()));
            values.put("totals.prepaid", clean(t.prepaid()));
            values.put("totals.amountDue", clean(t.amountDue()));
        }
        return values;
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }

    private static String text(String value, String field) {
        String text = clean(value);
        if (text.length() > MAX_TEXT) {
            throw invalid(field + " is too long (at most " + MAX_TEXT + " characters).");
        }
        return text.isEmpty() ? null : text;
    }

    private static BigDecimal amount(String value, String field) {
        String text = text(value, field);
        if (text == null) {
            return null;
        }
        if (!text.matches("-?\\d{1,15}(\\.\\d{1,6})?")) {
            throw invalid(field + ": '" + text + "' is not a number. Write it with a dot and no thousands "
                    + "separator, for example 1190.00.");
        }
        return new BigDecimal(text);
    }

    private static LocalDate date(String value, String field) {
        String text = text(value, field);
        if (text == null) {
            return null;
        }
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            throw invalid(field + ": '" + text + "' is not a date. Write it as YYYY-MM-DD, for example 2026-12-31.");
        }
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static ActionRefusedException invalid(String message) {
        return new ActionRefusedException(Reason.INVALID_INPUT, message);
    }
}
