package dev.rameshnaik.einvoice.parser;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.HostilePdfs;
import dev.rameshnaik.einvoice.Samples;
import dev.rameshnaik.einvoice.TestPdfs;
import dev.rameshnaik.einvoice.domain.Invoice;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;

/** The limits for PDF and plain XML files, and that large genuine files stay well within them. */
class ReadingBudgetTest {

    private static final InvoiceReader READER = InvoiceReader.withDefaultParsers();
    private static final String TOO_COMPLEX = "This file is too complex to be read safely.";

    @Test
    void theMemoryLimitAppliesToPdfAndXml() {
        for (String sample : new String[] {"valid-zugferd.pdf", "valid.xml", "valid-cii.xml"}) {
            assertEquals(TOO_COMPLEX, refusal(Samples.bytes(sample), new ReadingBudget(10_000, Duration.ofMinutes(1))),
                    sample);
        }
    }

    @Test
    void theTimeLimitAppliesToPdfAndXml() {
        for (String sample : new String[] {"valid-zugferd.pdf", "valid.xml", "valid-cii.xml"}) {
            assertEquals("Reading this file takes too long, so it was refused.",
                    refusal(Samples.bytes(sample), new ReadingBudget(Long.MAX_VALUE, Duration.ZERO)), sample);
        }
    }

    /** Half of the real limit is enough for files that fill the whole 5 MB. */
    @Test
    void largeGenuineInvoicesNeedLessThanHalfOfTheMemoryLimit() {
        byte[] ubl = withManyLines("valid.xml", "(?s)<cac:InvoiceLine>.*?</cac:InvoiceLine>");
        byte[] cii = withManyLines("valid-cii.xml",
                "(?s)<ram:IncludedSupplyChainTradeLineItem>.*?</ram:IncludedSupplyChainTradeLineItem>");
        assertTrue(readWithHalf(ubl).lines().size() > 9000);
        assertTrue(readWithHalf(cii).lines().size() > 4000);
        assertTrue(readWithHalf(TestPdfs.withAttachment("factur-x.xml", cii)).lines().size() > 4000);
    }

    @Test
    void readsAnXmlInvoiceWithALargeEmbeddedDocument() {
        byte[] document = new byte[3_500_000];
        new Random(1).nextBytes(document);
        String xml = new String(Samples.bytes("valid.xml"), StandardCharsets.UTF_8).replace("<cac:AccountingSupplierParty>",
                "<cac:AdditionalDocumentReference><cbc:ID>1</cbc:ID><cac:Attachment><cbc:EmbeddedDocumentBinaryObject "
                        + "mimeCode=\"application/pdf\" filename=\"a.pdf\">" + Base64.getEncoder().encodeToString(document)
                        + "</cbc:EmbeddedDocumentBinaryObject></cac:Attachment></cac:AdditionalDocumentReference>"
                        + "<cac:AccountingSupplierParty>");
        assertEquals("RE-2026-001", readWithHalf(xml.getBytes(StandardCharsets.UTF_8)).number());
    }

    @Test
    void refusesFilesAbove5Mb() {
        byte[] large = new byte[InvoiceReader.MAX_FILE_BYTES + 1];
        assertEquals("The file is larger than 5 MB.", refusal(large, new ReadingBudget()));
    }

    @Test
    void refusesMoreThan20000Lines() {
        String line = "<cac:InvoiceLine/>";
        assertEquals("The invoice has more than 20,000 lines, which is not supported.", refusal(
                HostilePdfs.withExtra(Samples.bytes("valid.xml"), line.repeat(20_001)), new ReadingBudget()));
        assertEquals(15_001, READER.read(HostilePdfs.withExtra(Samples.bytes("valid.xml"), line.repeat(15_000)))
                .lines().size());
    }

    @Test
    void refusesVeryLongTextsThatWouldBeSaved() {
        String xml = new String(Samples.bytes("valid.xml"), StandardCharsets.UTF_8);
        for (String[] text : new String[][] {{"RE-2026-001", "The invoice number"}, {"Beispiel Kunde AG", "The buyer name"}}) {
            assertTrue(xml.contains(text[0]));
            assertEquals(text[1] + " is longer than 500 characters.", refusal(
                    xml.replace(text[0], "x".repeat(501)).getBytes(StandardCharsets.UTF_8), new ReadingBudget()));
            READER.read(xml.replace(text[0], "x".repeat(500)).getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    void refusesVeryDeeplyNestedXml() {
        String nested = "<x>".repeat(100_000) + "</x>".repeat(100_000);
        assertEquals("The file is not valid XML.",
                refusal(HostilePdfs.withExtra(Samples.bytes("valid.xml"), nested), new ReadingBudget()));
    }

    /** Unpacking is done here and no longer by PDFBox, so the less common forms need a test. */
    @Test
    void readsTablesWithSeveralCompressionsOrNone() throws Exception {
        byte[] entries = new byte[16];
        entries[4] = 1;
        entries[6] = 9;
        byte[] zipped = HostilePdfs.zipped(entries, 1);
        String hex = HexFormat.of().formatHex(zipped) + ">";
        assertTableIsRead(HostilePdfs.withTable("/Size 4/W[1 2 1]", entries));
        assertTableIsRead(HostilePdfs.withTable("/Size 4/W[1 2 1]/Filter/FlateDecode", zipped));
        assertTableIsRead(HostilePdfs.withTable("/Size 4/W[1 2 1]/Filter[/ASCIIHexDecode/FlateDecode]",
                hex.getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    void theAttachmentIsUnchangedByTheLimits() {
        assertArrayEquals(Samples.bytes("valid-cii.xml"), PdfInvoiceExtractor.extract(Samples.bytes("valid-zugferd.pdf")));
    }

    /** Only a table that was really read leaves its settings in the trailer; a repaired file has none. */
    private static void assertTableIsRead(byte[] pdf) throws Exception {
        try (PDDocument document = new BoundedPdfParser(pdf, new ReadingBudget()).parse()) {
            assertTrue(document.getDocument().getTrailer().containsKey(COSName.W));
        }
    }

    /** Repeats the first line of the sample until the file has almost 5 MB. */
    private static byte[] withManyLines(String sample, String linePattern) {
        String xml = new String(Samples.bytes(sample), StandardCharsets.UTF_8);
        Matcher line = Pattern.compile(linePattern).matcher(xml);
        assertTrue(line.find());
        String more = line.group().repeat((5_000_000 - xml.length()) / line.group().length());
        return (xml.substring(0, line.end()) + more + xml.substring(line.end())).getBytes(StandardCharsets.UTF_8);
    }

    private static Invoice readWithHalf(byte[] file) {
        return READER.read(file, new ReadingBudget(ReadingBudget.MAX_ALLOCATED_BYTES / 2, ReadingBudget.MAX_TIME));
    }

    private static String refusal(byte[] file, ReadingBudget budget) {
        return assertThrows(InvalidInvoiceFileException.class, () -> READER.read(file, budget)).getMessage();
    }
}
