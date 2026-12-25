package dev.rameshnaik.einvoice.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.rameshnaik.einvoice.Samples;
import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.Invoice.InvoiceLine;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class CiiInvoiceParserTest {

    private final CiiInvoiceParser parser = new CiiInvoiceParser();

    @Test
    void readsTheSameInvoiceAsTheUblSample() {
        Invoice ubl = new XRechnungUblParser().parse(Samples.bytes("valid.xml"));
        assertEquals(ubl, parser.parse(Samples.bytes("valid-cii.xml")));
    }

    @Test
    void rejectsCreditNotes() {
        byte[] file = cii("<ram:TypeCode>380</ram:TypeCode>", "<ram:TypeCode>381</ram:TypeCode>");
        InvalidInvoiceFileException e = assertThrows(InvalidInvoiceFileException.class, () -> parser.parse(file));
        assertEquals("Credit notes (type code 381) are not supported yet.", e.getMessage());
    }

    @Test
    void rejectsExternalEntities() {
        byte[] attack = cii("<rsm:CrossIndustryInvoice xmlns:rsm=",
                "<!DOCTYPE rsm:CrossIndustryInvoice [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>\n"
                        + "<rsm:CrossIndustryInvoice xmlns:rsm=");
        assertThrows(InvalidInvoiceFileException.class, () -> parser.parse(attack));
    }

    @Test
    void rejectsBrokenDates() {
        InvalidInvoiceFileException e = assertThrows(InvalidInvoiceFileException.class,
                () -> parser.parse(cii("20261201", "2026-12-01")));
        assertEquals("IssueDateTime is not a valid date (expected format 102, YYYYMMDD).", e.getMessage());
        assertThrows(InvalidInvoiceFileException.class, () -> parser.parse(cii("20261201", "20260230")));
        assertThrows(InvalidInvoiceFileException.class,
                () -> parser.parse(cii("format=\"102\">20261201", "format=\"610\">20261201")));
        assertThrows(InvalidInvoiceFileException.class, () -> parser.parse(cii("20261231", "2026123")));
    }

    @Test
    void rejectsBrokenNumbers() {
        assertThrows(InvalidInvoiceFileException.class, () -> parser.parse(cii(">250.00<", ">1E999999<")));
    }

    @Test
    void prefersTheVatNumberOverTheLocalTaxNumber() {
        byte[] file = cii("<ram:SpecifiedTaxRegistration><ram:ID schemeID=\"VA\">",
                "<ram:SpecifiedTaxRegistration><ram:ID schemeID=\"FC\">201/113/40209</ram:ID></ram:SpecifiedTaxRegistration>"
                        + "<ram:SpecifiedTaxRegistration><ram:ID schemeID=\"VA\">");
        assertEquals("DE000000001", parser.parse(file).sellerTaxId());
    }

    @Test
    void usesTheLocalTaxNumberWhenThereIsNoVatNumber() {
        assertEquals("DE000000001", parser.parse(cii("schemeID=\"VA\"", "schemeID=\"FC\"")).sellerTaxId());
    }

    @Test
    void usesTheVatTotalInTheInvoiceCurrency() {
        byte[] file = cii("<ram:TaxTotalAmount currencyID=\"EUR\">",
                "<ram:TaxTotalAmount currencyID=\"USD\">205.00</ram:TaxTotalAmount>"
                        + "<ram:TaxTotalAmount currencyID=\"EUR\">");
        assertEquals(new BigDecimal("190.00"), parser.parse(file).totals().vat());
    }

    @Test
    void readsBasisQuantityAllowancesChargesPrepaidAndRounding() {
        String xml = new String(Samples.bytes("valid-cii.xml"), StandardCharsets.UTF_8);
        xml = replace(xml, "<ram:ChargeAmount>250.00</ram:ChargeAmount>",
                "<ram:ChargeAmount>25000.00</ram:ChargeAmount><ram:BasisQuantity unitCode=\"C62\">100</ram:BasisQuantity>");
        xml = replace(xml, "<ram:SpecifiedTradeSettlementLineMonetarySummation>",
                allowanceCharge(false, "100.00") + allowanceCharge(true, "20.00")
                        + "<ram:SpecifiedTradeSettlementLineMonetarySummation>");
        xml = replace(xml, "<ram:TaxBasisTotalAmount>",
                "<ram:ChargeTotalAmount>3.00</ram:ChargeTotalAmount><ram:AllowanceTotalAmount>5.00</ram:AllowanceTotalAmount>"
                        + "<ram:TaxBasisTotalAmount>");
        xml = replace(xml, "<ram:GrandTotalAmount>1190.00</ram:GrandTotalAmount>",
                "<ram:RoundingAmount>0.01</ram:RoundingAmount><ram:GrandTotalAmount>1190.00</ram:GrandTotalAmount>"
                        + "<ram:TotalPrepaidAmount>200.00</ram:TotalPrepaidAmount>");

        Invoice invoice = parser.parse(xml.getBytes(StandardCharsets.UTF_8));

        InvoiceLine line = invoice.lines().get(0);
        assertEquals(new BigDecimal("25000.00"), line.unitPrice());
        assertEquals(new BigDecimal("100"), line.baseQuantity());
        assertEquals(new BigDecimal("100.00"), line.allowances());
        assertEquals(new BigDecimal("20.00"), line.charges());
        assertEquals(new BigDecimal("5.00"), invoice.totals().allowances());
        assertEquals(new BigDecimal("3.00"), invoice.totals().charges());
        assertEquals(new BigDecimal("0.01"), invoice.totals().rounding());
        assertEquals(new BigDecimal("200.00"), invoice.totals().prepaid());
    }

    @Test
    void takesTheFirstDueDateAndTheFirstDescriptionFromSeveralPaymentTermsBlocks() {
        // The sample has one block with only a due date. This turns it into two blocks:
        // the first has only a description, the second has a description and the due date.
        String dueDate = "<ram:DueDateDateTime><udt:DateTimeString format=\"102\">20261231</udt:DateTimeString></ram:DueDateDateTime>";
        String twoBlocks = "<ram:Description>2% discount if paid within 10 days</ram:Description>"
                + "</ram:SpecifiedTradePaymentTerms><ram:SpecifiedTradePaymentTerms>"
                + "<ram:Description>Net 30 days</ram:Description>" + dueDate;

        Invoice invoice = parser.parse(cii(dueDate, twoBlocks));

        assertEquals(LocalDate.of(2026, 12, 31), invoice.dueDate());
        assertEquals("2% discount if paid within 10 days", invoice.paymentTerms());
    }

    @Test
    void rejectsTheMinimumAndBasicWlProfiles() {
        String xrechnung = "urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0";
        String[][] profiles = {{"urn:factur-x.eu:1p0:minimum", "MINIMUM"}, {"urn:factur-x.eu:1p0:basicwl", "BASIC WL"},
                {"urn:zugferd.de:2p0:minimum", "MINIMUM"}, {"urn:zugferd.de:2p0:basicwl", "BASIC WL"}};
        for (String[] profile : profiles) {
            InvalidInvoiceFileException e = assertThrows(InvalidInvoiceFileException.class,
                    () -> parser.parse(cii(xrechnung, profile[0])));
            assertEquals("The ZUGFeRD / Factur-X profile " + profile[1]
                    + " is not a full invoice and cannot be processed.", e.getMessage());
        }
    }

    @Test
    void acceptsTheFullBasicAndEn16931Profiles() {
        String xrechnung = "urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0";
        parser.parse(cii(xrechnung, "urn:cen.eu:en16931:2017#compliant#urn:factur-x.eu:1p0:basic"));
        parser.parse(cii(xrechnung, "urn:cen.eu:en16931:2017"));
    }

    @Test
    void countsChargeIndicatorOneAsACharge() {
        byte[] file = cii("<ram:SpecifiedTradeSettlementLineMonetarySummation>",
                allowanceCharge("1", "20.00") + allowanceCharge("0", "5.00")
                        + "<ram:SpecifiedTradeSettlementLineMonetarySummation>");
        InvoiceLine line = parser.parse(file).lines().get(0);
        assertEquals(new BigDecimal("20.00"), line.charges());
        assertEquals(new BigDecimal("5.00"), line.allowances());
    }

    @Test
    void rejectsUblFilesWhenCalledDirectly() {
        assertThrows(InvalidInvoiceFileException.class, () -> parser.parse(Samples.bytes("valid.xml")));
    }

    private static byte[] cii(String oldText, String newText) {
        return Samples.with("valid-cii.xml", oldText, newText);
    }

    private static String replace(String xml, String oldText, String newText) {
        if (!xml.contains(oldText)) {
            throw new IllegalArgumentException("Not in the sample: " + oldText);
        }
        return xml.replace(oldText, newText);
    }

    private static String allowanceCharge(boolean isCharge, String amount) {
        return allowanceCharge(String.valueOf(isCharge), amount);
    }

    private static String allowanceCharge(String isCharge, String amount) {
        return "<ram:SpecifiedTradeAllowanceCharge><ram:ChargeIndicator><udt:Indicator>" + isCharge
                + "</udt:Indicator></ram:ChargeIndicator><ram:ActualAmount>" + amount
                + "</ram:ActualAmount></ram:SpecifiedTradeAllowanceCharge>";
    }
}
