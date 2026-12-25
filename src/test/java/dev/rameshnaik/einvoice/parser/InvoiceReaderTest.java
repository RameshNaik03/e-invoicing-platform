package dev.rameshnaik.einvoice.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.rameshnaik.einvoice.Samples;
import dev.rameshnaik.einvoice.TestPdfs;
import java.nio.charset.StandardCharsets;
import java.util.Random;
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

    @Test
    void readsAZugferdPdfAsTheSameInvoiceAsTheCiiXml() {
        assertEquals(reader.read(Samples.bytes("valid-cii.xml")), reader.read(Samples.bytes("valid-zugferd.pdf")));
    }

    @Test
    void readsAUblXrechnungInsideAPdf() {
        byte[] pdf = TestPdfs.withAttachment("xrechnung.xml", Samples.bytes("valid.xml"));
        assertEquals(reader.read(Samples.bytes("valid.xml")), reader.read(pdf));
    }

    @Test
    void rejectsMinimumAndBasicWlProfilesInsidePdfs() {
        for (String[] profile : new String[][] {{"urn:factur-x.eu:1p0:minimum", "MINIMUM"},
                {"urn:factur-x.eu:1p0:basicwl", "BASIC WL"}}) {
            byte[] xml = Samples.with("valid-cii.xml",
                    "urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0", profile[0]);
            InvalidInvoiceFileException e = assertThrows(InvalidInvoiceFileException.class,
                    () -> reader.read(TestPdfs.withAttachment("factur-x.xml", xml)));
            assertEquals("The ZUGFeRD / Factur-X profile " + profile[1]
                    + " is not a full invoice and cannot be processed.", e.getMessage());
        }
    }

    @Test
    void blocksDoctypeInXmlInsideAPdf() {
        byte[] attack = Samples.with("valid-cii.xml", "<rsm:CrossIndustryInvoice xmlns:rsm=",
                "<!DOCTYPE rsm:CrossIndustryInvoice [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>\n"
                        + "<rsm:CrossIndustryInvoice xmlns:rsm=");
        InvalidInvoiceFileException e = assertThrows(InvalidInvoiceFileException.class,
                () -> reader.read(TestPdfs.withAttachment("factur-x.xml", attack)));
        assertEquals("The file is not valid XML.", e.getMessage());
    }

    /** Damaged PDFs must give a clear 400 answer, never an unexpected exception (a 500 server error). */
    @Test
    void corruptedPdfsNeverCauseUnexpectedExceptions() {
        String sample = new String(Samples.bytes("valid-zugferd.pdf"), StandardCharsets.ISO_8859_1);
        String[] tokens = {"<<", ">>", "[", "]", " 0 R", "-1", "99999999999", "/Kids", "/Names", "/Length",
                "obj", "endobj", "stream", "/EF", "()", "xref", "trailer"};
        Random random = new Random(42);
        for (int round = 0; round < 500; round++) {
            StringBuilder damaged = new StringBuilder(sample);
            for (int change = 0; change < 1 + random.nextInt(4); change++) {
                int at = 5 + random.nextInt(damaged.length() - 5);
                switch (random.nextInt(4)) {
                    case 0 -> damaged.insert(at, tokens[random.nextInt(tokens.length)]);
                    case 1 -> damaged.delete(at, Math.min(damaged.length(), at + 1 + random.nextInt(6)));
                    case 2 -> damaged.setLength(at);
                    default -> damaged.setCharAt(at, (char) random.nextInt(256));
                }
            }
            byte[] file = damaged.toString().getBytes(StandardCharsets.ISO_8859_1);
            try {
                reader.read(file);
            } catch (InvalidInvoiceFileException expected) {
                // A clear answer for the user. Any other exception fails the test.
            }
        }
    }

    private void assertUnsupported(String xml) {
        InvalidInvoiceFileException e = assertThrows(InvalidInvoiceFileException.class,
                () -> reader.read(xml.getBytes(StandardCharsets.UTF_8)));
        assertEquals("This is not a supported e-invoice. Only XRechnung files in UBL or CII format are supported so far.",
                e.getMessage());
    }
}
