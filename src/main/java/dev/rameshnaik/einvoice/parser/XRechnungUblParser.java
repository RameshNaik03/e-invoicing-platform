package dev.rameshnaik.einvoice.parser;

import static dev.rameshnaik.einvoice.parser.InvoiceXml.child;
import static dev.rameshnaik.einvoice.parser.InvoiceXml.children;
import static dev.rameshnaik.einvoice.parser.InvoiceXml.orZero;

import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.Invoice.InvoiceLine;
import dev.rameshnaik.einvoice.domain.Invoice.Totals;
import dev.rameshnaik.einvoice.domain.Invoice.VatBreakdown;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.w3c.dom.Element;

/** Reads the UBL form of an XRechnung. */
public class XRechnungUblParser implements InvoiceParser {

    /** Java alone would also accept years such as +999999999, which the database cannot store. */
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    private static final String INVOICE_NS = "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2";
    private static final String CAC = "urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2";
    private static final String CBC = "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2";

    @Override
    public boolean supports(Element root) {
        return INVOICE_NS.equals(root.getNamespaceURI()) && "Invoice".equals(root.getLocalName());
    }

    @Override
    public Invoice parse(Element root) {
        if (!supports(root)) {
            throw new InvalidInvoiceFileException(
                    "This is not a UBL invoice. Only XRechnung files in UBL format are supported so far.");
        }
        InvoiceXml.rejectCreditNote(text(root, "InvoiceTypeCode"));
        String currency = text(root, "DocumentCurrencyCode");
        Element taxTotal = taxTotalIn(currency, root);
        Element sums = child(root, CAC, "LegalMonetaryTotal");
        Element seller = path(root, "AccountingSupplierParty", "Party");
        Element buyer = path(root, "AccountingCustomerParty", "Party");

        return new Invoice(
                text(root, "CustomizationID"),
                text(root, "ID"),
                date(root, "IssueDate"),
                date(root, "DueDate"),
                text(child(root, CAC, "PaymentTerms"), "Note"),
                currency,
                text(root, "BuyerReference"),
                partyName(seller),
                taxId(seller),
                partyName(buyer),
                lines(root),
                vatBreakdown(taxTotal),
                new Totals(
                        decimal(sums, "LineExtensionAmount"),
                        orZero(decimal(sums, "AllowanceTotalAmount")),
                        orZero(decimal(sums, "ChargeTotalAmount")),
                        decimal(sums, "TaxExclusiveAmount"),
                        decimal(taxTotal, "TaxAmount"),
                        decimal(sums, "TaxInclusiveAmount"),
                        orZero(decimal(sums, "PrepaidAmount")),
                        orZero(decimal(sums, "PayableRoundingAmount")),
                        decimal(sums, "PayableAmount")));
    }

    private static List<InvoiceLine> lines(Element root) {
        List<InvoiceLine> result = new ArrayList<>();
        for (Element line : children(root, CAC, "InvoiceLine")) {
            Element price = child(line, CAC, "Price");
            BigDecimal allowances = BigDecimal.ZERO;
            BigDecimal charges = BigDecimal.ZERO;
            for (Element entry : children(line, CAC, "AllowanceCharge")) {
                BigDecimal amount = orZero(decimal(entry, "Amount"));
                String isCharge = text(entry, "ChargeIndicator");
                if ("true".equals(isCharge) || "1".equals(isCharge)) {
                    charges = charges.add(amount);
                } else {
                    allowances = allowances.add(amount);
                }
            }
            BigDecimal baseQuantity = decimal(price, "BaseQuantity");
            result.add(new InvoiceLine(
                    text(line, "ID"),
                    text(child(line, CAC, "Item"), "Name"),
                    decimal(line, "InvoicedQuantity"),
                    decimal(price, "PriceAmount"),
                    baseQuantity == null ? BigDecimal.ONE : baseQuantity,
                    allowances,
                    charges,
                    decimal(line, "LineExtensionAmount")));
        }
        return result;
    }

    private static List<VatBreakdown> vatBreakdown(Element taxTotal) {
        List<VatBreakdown> result = new ArrayList<>();
        for (Element subtotal : children(taxTotal, CAC, "TaxSubtotal")) {
            Element category = child(subtotal, CAC, "TaxCategory");
            result.add(new VatBreakdown(
                    text(category, "ID"),
                    orZero(decimal(category, "Percent")),
                    decimal(subtotal, "TaxableAmount"),
                    decimal(subtotal, "TaxAmount")));
        }
        return result;
    }

    /** A file may state the VAT total twice, in two currencies. We need the invoice currency. */
    private static Element taxTotalIn(String currency, Element root) {
        List<Element> totals = children(root, CAC, "TaxTotal");
        for (Element total : totals) {
            Element amount = child(total, CBC, "TaxAmount");
            if (amount != null && amount.getAttribute("currencyID").equals(currency)) {
                return total;
            }
        }
        return totals.isEmpty() ? null : totals.get(0);
    }

    private static String partyName(Element party) {
        String legalName = text(child(party, CAC, "PartyLegalEntity"), "RegistrationName");
        return legalName != null ? legalName : text(child(party, CAC, "PartyName"), "Name");
    }

    private static String taxId(Element party) {
        String other = null;
        for (Element scheme : children(party, CAC, "PartyTaxScheme")) {
            String id = text(scheme, "CompanyID");
            if ("VAT".equals(text(child(scheme, CAC, "TaxScheme"), "ID"))) {
                return id;
            }
            other = id;
        }
        return other;
    }

    private static Element path(Element start, String... names) {
        Element current = start;
        for (String name : names) {
            current = child(current, CAC, name);
        }
        return current;
    }

    private static String text(Element parent, String name) {
        return InvoiceXml.text(child(parent, CBC, name));
    }

    private static BigDecimal decimal(Element parent, String name) {
        return InvoiceXml.decimal(child(parent, CBC, name));
    }

    private static LocalDate date(Element parent, String name) {
        String value = text(parent, name);
        if (value == null) {
            return null;
        }
        if (!DATE.matcher(value).matches()) {
            throw invalidDate(name);
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw invalidDate(name);
        }
    }

    private static InvalidInvoiceFileException invalidDate(String name) {
        return new InvalidInvoiceFileException(name + " is not a valid date (expected YYYY-MM-DD).");
    }
}
