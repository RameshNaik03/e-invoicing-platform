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
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.w3c.dom.Element;

/** Reads the UN/CEFACT CII form of an XRechnung (Cross Industry Invoice) into the same Invoice as UBL. */
public class CiiInvoiceParser implements InvoiceParser {

    private static final String RSM = "urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100";
    private static final String RAM = "urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100";
    private static final String UDT = "urn:un:unece:uncefact:data:standard:UnqualifiedDataType:100";
    private static final Pattern DATE_102 = Pattern.compile("\\d{8}");

    /** ZUGFeRD / Factur-X profiles that carry only a summary, not every field a full invoice needs. */
    private static final Map<String, String> PARTIAL_PROFILES = Map.of(
            "urn:factur-x.eu:1p0:minimum", "MINIMUM",
            "urn:factur-x.eu:1p0:basicwl", "BASIC WL",
            "urn:zugferd.de:2p0:minimum", "MINIMUM",
            "urn:zugferd.de:2p0:basicwl", "BASIC WL");

    @Override
    public boolean supports(Element root) {
        return RSM.equals(root.getNamespaceURI()) && "CrossIndustryInvoice".equals(root.getLocalName());
    }

    @Override
    public Invoice parse(Element root) {
        if (!supports(root)) {
            throw new InvalidInvoiceFileException(
                    "This is not a CII invoice. Only XRechnung files in CII format are read here.");
        }
        String specificationId = text(child(child(root, RSM, "ExchangedDocumentContext"), RAM,
                "GuidelineSpecifiedDocumentContextParameter"), "ID");
        rejectPartialProfiles(specificationId);
        Element document = child(root, RSM, "ExchangedDocument");
        Element transaction = child(root, RSM, "SupplyChainTradeTransaction");
        Element agreement = child(transaction, RAM, "ApplicableHeaderTradeAgreement");
        Element settlement = child(transaction, RAM, "ApplicableHeaderTradeSettlement");
        Element sums = child(settlement, RAM, "SpecifiedTradeSettlementHeaderMonetarySummation");
        Element seller = child(agreement, RAM, "SellerTradeParty");
        Element buyer = child(agreement, RAM, "BuyerTradeParty");

        InvoiceXml.rejectCreditNote(text(document, "TypeCode"));
        String currency = text(settlement, "InvoiceCurrencyCode");

        // There can be several payment terms blocks: take the first due date and the first description.
        LocalDate dueDate = null;
        String paymentTerms = null;
        for (Element terms : children(settlement, RAM, "SpecifiedTradePaymentTerms")) {
            LocalDate date = date(terms, "DueDateDateTime");
            String description = text(terms, "Description");
            dueDate = dueDate != null ? dueDate : date;
            paymentTerms = paymentTerms != null ? paymentTerms : description;
        }

        return new Invoice(
                specificationId,
                text(document, "ID"),
                date(document, "IssueDateTime"),
                dueDate,
                paymentTerms,
                currency,
                text(agreement, "BuyerReference"),
                text(seller, "Name"),
                taxId(seller),
                text(buyer, "Name"),
                lines(transaction),
                vatBreakdown(settlement),
                new Totals(
                        decimal(sums, "LineTotalAmount"),
                        orZero(decimal(sums, "AllowanceTotalAmount")),
                        orZero(decimal(sums, "ChargeTotalAmount")),
                        decimal(sums, "TaxBasisTotalAmount"),
                        vatTotalIn(currency, sums),
                        decimal(sums, "GrandTotalAmount"),
                        orZero(decimal(sums, "TotalPrepaidAmount")),
                        orZero(decimal(sums, "RoundingAmount")),
                        decimal(sums, "DuePayableAmount")));
    }

    private static void rejectPartialProfiles(String id) {
        String profile = id == null ? null : PARTIAL_PROFILES.get(id.toLowerCase(Locale.ROOT));
        if (profile != null) {
            throw new InvalidInvoiceFileException("The ZUGFeRD / Factur-X profile " + profile
                    + " is not a full invoice and cannot be processed.");
        }
    }

    private static List<InvoiceLine> lines(Element transaction) {
        List<InvoiceLine> result = new ArrayList<>();
        for (Element line : children(transaction, RAM, "IncludedSupplyChainTradeLineItem")) {
            Element price = child(child(line, RAM, "SpecifiedLineTradeAgreement"), RAM, "NetPriceProductTradePrice");
            Element lineSettlement = child(line, RAM, "SpecifiedLineTradeSettlement");
            BigDecimal allowances = BigDecimal.ZERO;
            BigDecimal charges = BigDecimal.ZERO;
            for (Element entry : children(lineSettlement, RAM, "SpecifiedTradeAllowanceCharge")) {
                BigDecimal amount = orZero(decimal(entry, "ActualAmount"));
                String isCharge = InvoiceXml.text(child(child(entry, RAM, "ChargeIndicator"), UDT, "Indicator"));
                if ("true".equals(isCharge) || "1".equals(isCharge)) {
                    charges = charges.add(amount);
                } else {
                    allowances = allowances.add(amount);
                }
            }
            BigDecimal basisQuantity = decimal(price, "BasisQuantity");
            result.add(new InvoiceLine(
                    text(child(line, RAM, "AssociatedDocumentLineDocument"), "LineID"),
                    text(child(line, RAM, "SpecifiedTradeProduct"), "Name"),
                    decimal(child(line, RAM, "SpecifiedLineTradeDelivery"), "BilledQuantity"),
                    decimal(price, "ChargeAmount"),
                    basisQuantity == null ? BigDecimal.ONE : basisQuantity,
                    allowances,
                    charges,
                    decimal(child(lineSettlement, RAM, "SpecifiedTradeSettlementLineMonetarySummation"),
                            "LineTotalAmount")));
        }
        return result;
    }

    private static List<VatBreakdown> vatBreakdown(Element settlement) {
        List<VatBreakdown> result = new ArrayList<>();
        for (Element tax : children(settlement, RAM, "ApplicableTradeTax")) {
            result.add(new VatBreakdown(
                    text(tax, "CategoryCode"),
                    orZero(decimal(tax, "RateApplicablePercent")),
                    decimal(tax, "BasisAmount"),
                    decimal(tax, "CalculatedAmount")));
        }
        return result;
    }

    /** TaxTotalAmount can appear twice, in two currencies. We need the invoice currency. */
    private static BigDecimal vatTotalIn(String currency, Element sums) {
        List<Element> totals = children(sums, RAM, "TaxTotalAmount");
        for (Element total : totals) {
            if (total.getAttribute("currencyID").equals(currency)) {
                return InvoiceXml.decimal(total);
            }
        }
        return totals.isEmpty() ? null : InvoiceXml.decimal(totals.get(0));
    }

    /** The VAT number (scheme "VA") comes first. Otherwise the local tax number (scheme "FC"). */
    private static String taxId(Element party) {
        String other = null;
        for (Element registration : children(party, RAM, "SpecifiedTaxRegistration")) {
            Element id = child(registration, RAM, "ID");
            String value = InvoiceXml.text(id);
            if (value != null && "VA".equals(id.getAttribute("schemeID"))) {
                return value;
            }
            other = other != null ? other : value;
        }
        return other;
    }

    private static String text(Element parent, String name) {
        return InvoiceXml.text(child(parent, RAM, name));
    }

    private static BigDecimal decimal(Element parent, String name) {
        return InvoiceXml.decimal(child(parent, RAM, name));
    }

    /** CII dates look like <udt:DateTimeString format="102">20261231</udt:DateTimeString>. */
    private static LocalDate date(Element parent, String name) {
        Element dateTime = child(child(parent, RAM, name), UDT, "DateTimeString");
        String value = InvoiceXml.text(dateTime);
        if (value == null) {
            return null;
        }
        if (!"102".equals(dateTime.getAttribute("format")) || !DATE_102.matcher(value).matches()) {
            throw invalidDate(name);
        }
        try {
            return LocalDate.parse(value, DateTimeFormatter.BASIC_ISO_DATE);
        } catch (DateTimeParseException e) {
            throw invalidDate(name);
        }
    }

    private static InvalidInvoiceFileException invalidDate(String name) {
        return new InvalidInvoiceFileException(name + " is not a valid date (expected format 102, YYYYMMDD).");
    }
}
