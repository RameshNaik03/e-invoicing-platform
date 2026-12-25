package dev.rameshnaik.einvoice;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes samples/valid-zugferd.pdf from samples/valid-cii.xml. Run it again only if the CII sample changes.
 * PdfInvoiceExtractorTest checks that the stored PDF still contains exactly valid-cii.xml.
 */
public final class WriteSamplePdf {

    private WriteSamplePdf() {
    }

    public static void main(String[] args) throws IOException {
        byte[] pdf = TestPdfs.withAttachment("factur-x.xml", Samples.bytes("valid-cii.xml"));
        Files.write(Path.of("samples", "valid-zugferd.pdf"), pdf);
        System.out.println("Wrote samples/valid-zugferd.pdf (" + pdf.length + " bytes)");
    }
}
