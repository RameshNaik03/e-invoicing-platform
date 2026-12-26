package dev.rameshnaik.einvoice.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.rameshnaik.einvoice.Samples;
import dev.rameshnaik.einvoice.domain.Invoice;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class XRechnungUblParserTest {

    private final XRechnungUblParser parser = new XRechnungUblParser();

    @Test
    void readsAllImportantFields() {
        Invoice invoice = parser.parse(Samples.bytes("valid.xml"));

        assertEquals("urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0", invoice.specificationId());
        assertEquals("RE-2026-001", invoice.number());
        assertEquals(LocalDate.of(2026, 12, 1), invoice.issueDate());
        assertEquals("Muster Büro GmbH", invoice.sellerName());
        assertEquals("DE000000001", invoice.sellerTaxId());
        assertEquals("Beispiel Kunde AG", invoice.buyerName());
        assertEquals(new BigDecimal("1190.00"), invoice.totals().gross());
        assertEquals("Office chair", invoice.lines().get(0).itemName());
    }

    @Test
    void doesNotUseALineIdWhenTheInvoiceNumberIsMissing() {
        assertNull(parser.parse(Samples.bytes("missing-fields.xml")).number());
    }

    @Test
    void usesTheVatTotalInTheInvoiceCurrency() {
        byte[] file = Samples.validWith("  <cac:TaxTotal>",
                "  <cac:TaxTotal><cbc:TaxAmount currencyID=\"USD\">205.00</cbc:TaxAmount></cac:TaxTotal>\n  <cac:TaxTotal>");
        assertEquals(new BigDecimal("190.00"), parser.parse(file).totals().vat());
    }

    @Test
    void rejectsFilesThatAreNotXml() {
        assertThrows(InvalidInvoiceFileException.class, () -> parser.parse("hello".getBytes(StandardCharsets.UTF_8)));
        assertThrows(InvalidInvoiceFileException.class, () -> parser.parse(new byte[0]));
    }

    @Test
    void rejectsOtherXmlDocuments() {
        assertThrows(InvalidInvoiceFileException.class,
                () -> parser.parse("<Invoice/>".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void rejectsExternalEntities() {
        byte[] attack = Samples.validWith("<Invoice xmlns=",
                "<!DOCTYPE Invoice [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>\n<Invoice xmlns=");
        assertThrows(InvalidInvoiceFileException.class, () -> parser.parse(attack));
    }

    @Test
    void rejectsBrokenNumbersAndDates() {
        assertThrows(InvalidInvoiceFileException.class,
                () -> parser.parse(Samples.validWith(">250.00<", ">1E999999<")));
        assertThrows(InvalidInvoiceFileException.class,
                () -> parser.parse(Samples.validWith("2026-12-01", "01.12.2026")));
    }

    @Test
    void rejectsCreditNotes() {
        byte[] file = Samples.validWith("<cbc:InvoiceTypeCode>380<", "<cbc:InvoiceTypeCode>381<");
        InvalidInvoiceFileException e = assertThrows(InvalidInvoiceFileException.class, () -> parser.parse(file));
        assertEquals("Credit notes (type code 381) are not supported yet.", e.getMessage());
    }
}
