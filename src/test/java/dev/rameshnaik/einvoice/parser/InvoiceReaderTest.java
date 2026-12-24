package dev.rameshnaik.einvoice.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.rameshnaik.einvoice.Samples;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class InvoiceReaderTest {

    private final InvoiceReader reader = InvoiceReader.withDefaultParsers();

    @Test
    void picksTheParserFromTheRootElement() {
        assertEquals(new XRechnungUblParser().parse(Samples.bytes("valid.xml")), reader.read(Samples.bytes("valid.xml")));
        assertEquals(new CiiInvoiceParser().parse(Samples.bytes("valid-cii.xml")),
                reader.read(Samples.bytes("valid-cii.xml")));
    }

    @Test
    void rejectsUnknownXml() {
        assertUnsupported("<Invoice/>");
        assertUnsupported("<CreditNote xmlns=\"urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2\"/>");
        assertUnsupported("<CrossIndustryInvoice/>");
    }

    @Test
    void keepsTheMessageForFilesThatAreNotXml() {
        InvalidInvoiceFileException e = assertThrows(InvalidInvoiceFileException.class,
                () -> reader.read("hello".getBytes(StandardCharsets.UTF_8)));
        assertEquals("The file is not valid XML.", e.getMessage());
        assertThrows(InvalidInvoiceFileException.class, () -> reader.read(new byte[0]));
    }

    @Test
    void rejectsExternalEntitiesInBothFormats() {
        byte[] ubl = Samples.validWith("<Invoice xmlns=",
                "<!DOCTYPE Invoice [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>\n<Invoice xmlns=");
        byte[] cii = Samples.with("valid-cii.xml", "<rsm:CrossIndustryInvoice xmlns:rsm=",
                "<!DOCTYPE rsm:CrossIndustryInvoice [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>\n"
                        + "<rsm:CrossIndustryInvoice xmlns:rsm=");
        assertEquals("The file is not valid XML.",
                assertThrows(InvalidInvoiceFileException.class, () -> reader.read(ubl)).getMessage());
        assertEquals("The file is not valid XML.",
                assertThrows(InvalidInvoiceFileException.class, () -> reader.read(cii)).getMessage());
    }

    private void assertUnsupported(String xml) {
        InvalidInvoiceFileException e = assertThrows(InvalidInvoiceFileException.class,
                () -> reader.read(xml.getBytes(StandardCharsets.UTF_8)));
        assertEquals("This is not a supported e-invoice. Only XRechnung files in UBL or CII format are supported so far.",
                e.getMessage());
    }
}
