package dev.rameshnaik.einvoice.parser;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.Samples;
import dev.rameshnaik.einvoice.TestPdfs;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

class PdfInvoiceExtractorTest {

    private static final byte[] CII = Samples.bytes("valid-cii.xml");

    @Test
    void theSamplePdfContainsExactlyTheCiiSample() {
        assertArrayEquals(CII, PdfInvoiceExtractor.extract(Samples.bytes("valid-zugferd.pdf")));
    }

    @Test
    void theSamplePdfHasAReadablePage() throws IOException {
        try (PDDocument document = Loader.loadPDF(Samples.bytes("valid-zugferd.pdf"))) {
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("INVOICE RE-2026-001"));
            assertTrue(text.contains("Muster Büro GmbH"));
            assertTrue(text.contains("1190.00 EUR"));
        }
    }

    @Test
    void detectsPdfsByContentOnly() {
        assertTrue(PdfInvoiceExtractor.isPdf(Samples.bytes("valid-zugferd.pdf")));
        assertFalse(PdfInvoiceExtractor.isPdf(CII));
        assertFalse(PdfInvoiceExtractor.isPdf("%PDF".getBytes(StandardCharsets.US_ASCII)));
        assertFalse(PdfInvoiceExtractor.isPdf(new byte[0]));
    }

    @Test
    void acceptsTheThreeAttachmentNamesInAnyCase() {
        for (String name : new String[] {"factur-x.xml", "FACTUR-X.XML", "ZUGFeRD-invoice.xml", "Xrechnung.xml"}) {
            assertArrayEquals(CII, PdfInvoiceExtractor.extract(TestPdfs.withAttachment(name, CII)), name);
        }
    }

    @Test
    void readsUncompressedAttachments() {
        assertArrayEquals(CII, PdfInvoiceExtractor.extract(
                TestPdfs.withAttachments(Map.of("factur-x.xml", CII), null)));
    }

    @Test
    void rejectsPdfsWithoutInvoiceXml() {
        assertNoInvoiceXml(TestPdfs.withAttachments(Map.of(), COSName.FLATE_DECODE));
        assertNoInvoiceXml(TestPdfs.withAttachment("notes.xml", CII));
        assertNoInvoiceXml(TestPdfs.withAttachment("factur-x.xml.bak", CII));
    }

    @Test
    void rejectsMoreThanOneInvoiceXml() {
        Map<String, byte[]> two = new LinkedHashMap<>();
        two.put("factur-x.xml", CII);
        two.put("xrechnung.xml", Samples.bytes("valid.xml"));
        assertMessage("This PDF contains more than one invoice XML, so it is not clear which one counts.",
                TestPdfs.withAttachments(two, COSName.FLATE_DECODE));
    }

    @Test
    void rejectsPasswordProtectedAndEncryptedPdfs() {
        String message = "Password-protected or encrypted PDFs are not accepted.";
        assertMessage(message, TestPdfs.encrypted(CII, "owner-secret", "user-secret"));
        assertMessage(message, TestPdfs.encrypted(CII, "owner-secret", ""));
    }

    @Test
    void rejectsDamagedPdfs() {
        String message = "The PDF file is damaged or cannot be read.";
        assertMessage(message, "%PDF-1.7\n%%EOF\n".getBytes(StandardCharsets.US_ASCII));
        assertMessage(message, "%PDF-this is not a pdf at all".getBytes(StandardCharsets.US_ASCII));
        byte[] sample = Samples.bytes("valid-zugferd.pdf");
        assertMessage(message, Arrays.copyOf(sample, 20));
    }

    @Test
    void stopsReadingAnAttachmentAbove5MbAfterDecompression() {
        byte[] huge = new byte[PdfInvoiceExtractor.MAX_XML_BYTES + 1];
        Arrays.fill(huge, (byte) ' ');
        byte[] pdf = TestPdfs.withAttachment("factur-x.xml", huge);
        assertTrue(pdf.length < 100_000, "the compressed PDF itself is small: " + pdf.length);
        assertMessage("The invoice XML in the PDF is larger than 5 MB.", pdf);
    }

    @Test
    void acceptsAnAttachmentOfExactly5Mb() {
        byte[] limit = new byte[PdfInvoiceExtractor.MAX_XML_BYTES];
        Arrays.fill(limit, (byte) ' ');
        assertEquals(limit.length, PdfInvoiceExtractor.extract(TestPdfs.withAttachment("factur-x.xml", limit)).length);
    }

    @Test
    void rejectsUnsupportedCompression() {
        assertMessage("The invoice XML in the PDF is compressed in a way that is not supported.",
                TestPdfs.withAttachments(Map.of("factur-x.xml", CII), COSName.ASCII_HEX_DECODE));
    }

    @Test
    void rejectsALoopInTheAttachmentTree() {
        COSDictionary root = new COSDictionary();
        COSDictionary child = new COSDictionary();
        root.setItem(COSName.KIDS, kids(child));
        child.setItem(COSName.KIDS, kids(root));
        assertMessage("The attachment list of the PDF contains a loop or is nested too deeply.",
                TestPdfs.withEmbeddedFilesTree(root));
    }

    @Test
    void rejectsAVeryDeepAttachmentTree() {
        COSDictionary root = new COSDictionary();
        COSDictionary current = root;
        for (int i = 0; i < 100; i++) {
            COSDictionary next = new COSDictionary();
            current.setItem(COSName.KIDS, kids(next));
            current = next;
        }
        assertMessage("The attachment list of the PDF contains a loop or is nested too deeply.",
                TestPdfs.withEmbeddedFilesTree(root));
    }

    private static COSArray kids(COSDictionary kid) {
        COSArray array = new COSArray();
        array.add(kid);
        return array;
    }

    private static void assertNoInvoiceXml(byte[] pdf) {
        assertMessage("This PDF contains no ZUGFeRD, Factur-X or XRechnung invoice XML "
                + "(an attachment named factur-x.xml, zugferd-invoice.xml or xrechnung.xml).", pdf);
    }

    private static void assertMessage(String message, byte[] pdf) {
        InvalidInvoiceFileException e = assertThrows(InvalidInvoiceFileException.class,
                () -> PdfInvoiceExtractor.extract(pdf));
        assertEquals(message, e.getMessage());
    }
}
