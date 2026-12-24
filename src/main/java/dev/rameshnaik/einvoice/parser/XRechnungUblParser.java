package dev.rameshnaik.einvoice.parser;

import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.Invoice.InvoiceLine;
import dev.rameshnaik.einvoice.domain.Invoice.Totals;
import dev.rameshnaik.einvoice.domain.Invoice.VatBreakdown;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/** Reads the UBL form of an XRechnung. The CII form and ZUGFeRD follow in phase 2. */
public class XRechnungUblParser {

    private static final String INVOICE_NS = "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2";
    private static final String CAC = "urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2";
    private static final String CBC = "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2";
    private static final Pattern DECIMAL = Pattern.compile("[+-]?(\\d{1,18}(\\.\\d{0,10})?|\\.\\d{1,10})");

    public Invoice parse(byte[] file) {
        Element root = readXml(file);
        if (!INVOICE_NS.equals(root.getNamespaceURI()) || !"Invoice".equals(root.getLocalName())) {
            throw new InvalidInvoiceFileException(
                    "This is not a UBL invoice. Only XRechnung files in UBL format are supported so far.");
        }
        String currency = text(root, "DocumentCurrencyCode");
        Element taxTotal = taxTotalIn(currency, root);
        Element sums = child(root, CAC, "LegalMonetaryTotal");
        Element seller = path(root, "AccountingSupplierParty", "Party");
        Element buyer = path(root, "AccountingCustomerParty", "Party");

        return new Invoice(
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

    /**
     * Uploaded files are untrusted. Forbidding DOCTYPE blocks XXE attacks, where an XML file
     * tricks the server into reading its own local files or calling other servers.
     */
    private static Element readXml(byte[] file) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler());
            return builder.parse(new ByteArrayInputStream(file)).getDocumentElement();
        } catch (SAXException | IOException e) {
            throw new InvalidInvoiceFileException("The file is not valid XML.");
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("The secure XML parser is not available", e);
        }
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

    private static Element child(Element parent, String namespace, String name) {
        List<Element> found = children(parent, namespace, name);
        return found.isEmpty() ? null : found.get(0);
    }

    /** Direct children only, so the ID of a line is never mistaken for the ID of the invoice. */
    private static List<Element> children(Element parent, String namespace, String name) {
        List<Element> result = new ArrayList<>();
        if (parent == null) {
            return result;
        }
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && namespace.equals(element.getNamespaceURI())
                    && name.equals(element.getLocalName())) {
                result.add(element);
            }
        }
        return result;
    }

    private static String text(Element parent, String name) {
        Element element = child(parent, CBC, name);
        if (element == null) {
            return null;
        }
        String value = element.getTextContent().strip();
        return value.isEmpty() ? null : value;
    }

    private static BigDecimal decimal(Element parent, String name) {
        String value = text(parent, name);
        if (value == null) {
            return null;
        }
        if (!DECIMAL.matcher(value).matches()) {
            throw new InvalidInvoiceFileException(name + " is not a valid number.");
        }
        return new BigDecimal(value);
    }

    private static LocalDate date(Element parent, String name) {
        String value = text(parent, name);
        try {
            return value == null ? null : LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new InvalidInvoiceFileException(name + " is not a valid date (expected YYYY-MM-DD).");
        }
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
