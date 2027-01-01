package dev.rameshnaik.einvoice.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.Samples;
import dev.rameshnaik.einvoice.TestPdfs;
import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.InvoiceSource;
import dev.rameshnaik.einvoice.domain.InvoiceStatus;
import dev.rameshnaik.einvoice.parser.CiiInvoiceParser;
import dev.rameshnaik.einvoice.parser.InvoiceReader;
import dev.rameshnaik.einvoice.parser.XRechnungUblParser;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class InvoiceValidatorTest {

    private final XRechnungUblParser parser = new XRechnungUblParser();
    private final InvoiceValidator validator = InvoiceValidator.withDefaultRules();

    @Test
    void validInvoiceHasNoFindings() {
        List<Finding> findings = check(Samples.bytes("valid.xml"));
        assertEquals(List.of(), findings);
        assertEquals(InvoiceStatus.READY_FOR_APPROVAL, InvoiceStatus.from(findings));
    }

    @Test
    void explainsWrongVat() {
        List<Finding> findings = check(Samples.bytes("wrong-vat.xml"));
        assertEquals(List.of(Finding.error("BR-CO-17",
                "VAT at 19% should be 190.00, but the invoice says 150.00.", new BigDecimal("190.00"), new BigDecimal("150.00"))), findings);
        assertEquals(InvoiceStatus.NEEDS_REVIEW, InvoiceStatus.from(findings));
    }

    @Test
    void reportsAllMissingFieldsTogether() {
        assertEquals(List.of("BR-02", "BR-DE-15", "BR-CO-25"), codes(Samples.bytes("missing-fields.xml")));
    }

    @Test
    void findsWrongLineAmount() {
        assertEquals(List.of("LINE-03"), codes(Samples.validWith(">250.00<", ">240.00<")));
    }

    @Test
    void findsWrongTotalWithVat() {
        assertEquals(List.of("BR-CO-15"), codes(Samples.validWith("1190.00", "1200.00")));
    }

    @Test
    void usesTheBaseQuantityOfThePrice() {
        byte[] file = Samples.validWith(">250.00</cbc:PriceAmount>",
                ">25000.00</cbc:PriceAmount><cbc:BaseQuantity unitCode=\"C62\">100</cbc:BaseQuantity>");
        assertEquals(List.of(), codes(file));
    }

    @Test
    void appliesLineDiscounts() {
        byte[] file = Samples.validWith("    <cac:Item>",
                "    <cac:AllowanceCharge><cbc:ChargeIndicator>false</cbc:ChargeIndicator>"
                        + "<cbc:Amount currencyID=\"EUR\">100.00</cbc:Amount></cac:AllowanceCharge>\n    <cac:Item>");
        assertEquals(List.of("LINE-03"), codes(file));
    }

    @Test
    void ignoresTrailingZeros() {
        assertEquals(List.of(), codes(Samples.validWith("1190.00", "1190.0")));
    }

    @Test
    void findsDueDateBeforeIssueDate() {
        List<Finding> findings = check(Samples.validWith(">2026-12-31</cbc:DueDate>", ">2026-11-15</cbc:DueDate>"));
        assertEquals(List.of(Finding.error("DATE-01",
                "The due date 2026-11-15 is before the issue date 2026-12-01.")), findings);
    }

    @Test
    void acceptsDueDateOnIssueDate() {
        assertEquals(List.of(), codes(Samples.validWith(">2026-12-31</cbc:DueDate>", ">2026-12-01</cbc:DueDate>")));
    }

    @Test
    void missingDueDateIsLeftToRequiredFields() {
        assertEquals(List.of("BR-CO-25"), codes(Samples.validWith("<cbc:DueDate>2026-12-31</cbc:DueDate>", "")));
    }

    @Test
    void validCiiInvoiceHasNoFindings() {
        assertEquals(List.of(), validator.validate(new CiiInvoiceParser().parse(Samples.bytes("valid-cii.xml"))));
    }

    @Test
    void validZugferdPdfHasNoFindings() {
        assertEquals(List.of(), validator.validate(InvoiceReader.withDefaultParsers().read(Samples.bytes("valid-zugferd.pdf"))));
    }

    @Test
    void everyRuleThatComparesAmountsReportsBothOfThem() {
        assertEquals(List.of("LINE-03 960.00 1000.00"), amounts(">250.00<", ">240.00<"));
        assertEquals(List.of("BR-CO-17 190.00 150.00"), amounts(Samples.bytes("wrong-vat.xml")));
        assertEquals(List.of("BR-CO-14 190.00 191.00", "BR-CO-15 1191.00 1190.00"),
                amounts("<cac:TaxTotal>\n    <cbc:TaxAmount currencyID=\"EUR\">190.00",
                        "<cac:TaxTotal>\n    <cbc:TaxAmount currencyID=\"EUR\">191.00"));
        assertEquals(List.of("BR-CO-10 1000.00 990.00", "BR-CO-13 990.00 1000.00"),
                amounts("<cac:LegalMonetaryTotal>\n    <cbc:LineExtensionAmount currencyID=\"EUR\">1000.00",
                        "<cac:LegalMonetaryTotal>\n    <cbc:LineExtensionAmount currencyID=\"EUR\">990.00"));
        assertEquals(List.of("BR-CO-16 1190.00 1100.00"),
                amounts("<cbc:PayableAmount currencyID=\"EUR\">1190.00", "<cbc:PayableAmount currencyID=\"EUR\">1100.00"));
    }

    @Test
    void otherProblemsHaveNoAmounts() {
        assertEquals(List.of("BR-02 null null", "BR-DE-15 null null", "BR-CO-25 null null"),
                amounts(Samples.bytes("missing-fields.xml")));
    }

    private List<String> amounts(String oldText, String newText) {
        return amounts(Samples.validWith(oldText, newText));
    }

    private List<String> amounts(byte[] file) {
        return check(file).stream().map(f -> f.code() + " " + f.expected() + " " + f.actual()).toList();
    }

    // --- BR-01 and BR-DE-15: which standard does the file follow? ---

    private static final String XRECHNUNG = "urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0";
    private static final String FACTUR_X_EN16931 = "urn:cen.eu:en16931:2017";
    private static final String FACTUR_X_BASIC = "urn:cen.eu:en16931:2017#compliant#urn:factur-x.eu:1p0:basic";
    private static final String UBL_REFERENCE = "<cbc:BuyerReference>PO-4711</cbc:BuyerReference>";
    private static final String CII_REFERENCE = "<ram:BuyerReference>PO-4711</ram:BuyerReference>";

    @Test
    void ublNeedsABuyerReferenceOnlyAsXRechnung() {
        assertEquals(List.of("BR-DE-15"), codesOf(sample("valid.xml", UBL_REFERENCE, "")));
        assertEquals(List.of("BR-DE-15"),
                codesOf(sample("valid.xml", UBL_REFERENCE, "", XRECHNUNG, XRECHNUNG.toUpperCase(Locale.ROOT))));
        assertEquals(List.of(), codesOf(sample("valid.xml", UBL_REFERENCE, "", XRECHNUNG, "urn:cen.eu:en16931:2017")));
    }

    @Test
    void ciiNeedsABuyerReferenceOnlyAsXRechnung() {
        assertEquals(List.of("BR-DE-15"), codesOf(sample("valid-cii.xml", CII_REFERENCE, "")));
        assertEquals(List.of("BR-DE-15"),
                codesOf(sample("valid-cii.xml", CII_REFERENCE, "", XRECHNUNG, XRECHNUNG.toUpperCase(Locale.ROOT))));
    }

    @Test
    void facturXNeedsNoBuyerReferenceAsXmlOrInsideAPdf() {
        for (String profile : List.of(FACTUR_X_EN16931, FACTUR_X_BASIC)) {
            byte[] xml = sample("valid-cii.xml", CII_REFERENCE, "", XRECHNUNG, profile);
            assertEquals(List.of(), codesOf(xml), profile);
            assertEquals(List.of(), codesOf(TestPdfs.withAttachment("factur-x.xml", xml)), profile);
        }
    }

    @Test
    void aMissingSpecificationIsReportedInsteadOfTheBuyerReference() {
        String ubl = "<cbc:CustomizationID>" + XRECHNUNG + "</cbc:CustomizationID>";
        assertEquals(List.of("BR-01"), codesOf(sample("valid.xml", UBL_REFERENCE, "", ubl, "")));
        assertEquals(List.of("BR-01"), codesOf(sample("valid.xml", ubl, "<cbc:CustomizationID> </cbc:CustomizationID>")));

        byte[] cii = sample("valid-cii.xml", CII_REFERENCE, "", "<ram:ID>" + XRECHNUNG + "</ram:ID>", "");
        assertEquals(List.of("BR-01"), codesOf(cii));
        assertEquals(List.of("BR-01"), codesOf(TestPdfs.withAttachment("factur-x.xml", cii)));
    }

    @Test
    void valuesConfirmedFromAPlainPdfNeedNoSpecificationButFollowAllOtherRules() {
        Invoice noSpecification = InvoiceReader.withDefaultParsers().read(sample("valid.xml", UBL_REFERENCE, "",
                "<cbc:CustomizationID>" + XRECHNUNG + "</cbc:CustomizationID>", "",
                "<cbc:ID>RE-2026-001</cbc:ID>", ""));
        assertEquals(List.of("BR-02"), validator.validate(noSpecification, InvoiceSource.AI_CONFIRMED).stream()
                .map(finding -> finding.code()).toList());
    }

    /** A sample with several pieces of text replaced: old, new, old, new... */
    private static byte[] sample(String name, String... replacements) {
        String xml = new String(Samples.bytes(name), StandardCharsets.UTF_8);
        for (int i = 0; i < replacements.length; i += 2) {
            assertTrue(xml.contains(replacements[i]), "Not in the sample: " + replacements[i]);
            xml = xml.replace(replacements[i], replacements[i + 1]);
        }
        return xml.getBytes(StandardCharsets.UTF_8);
    }

    private List<String> codesOf(byte[] file) {
        return validator.validate(InvoiceReader.withDefaultParsers().read(file)).stream().map(finding -> finding.code()).toList();
    }

    private List<Finding> check(byte[] file) {
        return validator.validate(parser.parse(file));
    }

    private List<String> codes(byte[] file) {
        return check(file).stream().map(finding -> finding.code()).toList();
    }
}
