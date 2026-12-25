package dev.rameshnaik.einvoice.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.rameshnaik.einvoice.Samples;
import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.InvoiceStatus;
import dev.rameshnaik.einvoice.parser.CiiInvoiceParser;
import dev.rameshnaik.einvoice.parser.InvoiceReader;
import dev.rameshnaik.einvoice.parser.XRechnungUblParser;
import java.util.List;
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
                "VAT at 19% should be 190.00, but the invoice says 150.00.")), findings);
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

    private List<Finding> check(byte[] file) {
        return validator.validate(parser.parse(file));
    }

    private List<String> codes(byte[] file) {
        return check(file).stream().map(Finding::code).toList();
    }
}
