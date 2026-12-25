package dev.rameshnaik.einvoice;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Writes samples/plain-invoice.pdf: a PDF invoice with no invoice XML, for trying out reading with AI. */
public final class WritePlainSamplePdf {

    private WritePlainSamplePdf() {
    }

    public static void main(String[] args) throws IOException {
        byte[] pdf = TestPdfs.plain(TestPdfs.PLAIN_PAGE);
        Files.write(Path.of("samples", "plain-invoice.pdf"), pdf);
        System.out.println("Wrote samples/plain-invoice.pdf (" + pdf.length + " bytes)");
    }
}
