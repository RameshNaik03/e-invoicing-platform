package dev.rameshnaik.einvoice.parser;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.management.ThreadMXBean;
import dev.rameshnaik.einvoice.HostilePdfs;
import dev.rameshnaik.einvoice.Samples;
import dev.rameshnaik.einvoice.TestPdfs;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** SEC-02: no uploaded file may use up the memory or keep the server busy, whatever is inside. */
class PdfLimitsTest {

    private static final byte[] CII = Samples.bytes("valid-cii.xml");
    private static final String TOO_COMPLEX = "This file is too complex to be read safely.";
    private static final String BROKEN_TREE =
            "The attachment list of the PDF contains a loop or is nested too deeply.";
    private static final InvoiceReader READER = InvoiceReader.withDefaultParsers();
    /** The limit of 96 MB and a margin for what happens between two checks. */
    private static final long MAX_MB = 110;

    @Test
    void refusesATableThatUnpacksToMoreThanTheMemory() {
        byte[] pdf = HostilePdfs.tableThatUnpacksTo600Mb();
        assertTrue(pdf.length < 1_000_000, "the file itself is small: " + pdf.length);
        assertRefusedCheaply(TOO_COMPLEX, pdf);
    }

    @Test
    void refusesATinyFileThatClaimsBillionsOfEntries() {
        byte[] pdf = HostilePdfs.tableWithTwoBillionEmptyEntries();
        assertTrue(pdf.length < 1000, "the file itself is tiny: " + pdf.length);
        assertRefusedCheaply(TOO_COMPLEX, pdf);
    }

    @Test
    void refusesMillionsOfTableEntries() {
        assertRefusedCheaply(TOO_COMPLEX, HostilePdfs.tableWith40MillionEntries());
    }

    @Test
    void refusesHugeTableRows() {
        assertRefusedCheaply(TOO_COMPLEX, HostilePdfs.tableWithHugeRows());
    }

    @Test
    void refusesUncompressedContentThatNeedsTooMuchMemory() {
        assertRefusedCheaply(TOO_COMPLEX, HostilePdfs.attachmentListOfEmptyLists());
    }

    @Test
    void aDamagedPageListDoesNotKeepTheServerBusy() {
        assertRefusedCheaply(TOO_COMPLEX, HostilePdfs.pageListThatIsSlowToRepair());
    }

    @Test
    void deeplyNestedPagesDoNotOverflowTheStack() {
        assertRefusedCheaply(null, HostilePdfs.deeplyNestedPages());
    }

    @Test
    void refusesAttachmentListsThatSeveralNodesShare() {
        assertRefusedCheaply(BROKEN_TREE, HostilePdfs.nodesSharingOneAttachmentList());
        assertRefusedCheaply(BROKEN_TREE, HostilePdfs.nodesSharingOneListOfChildren());
    }

    @Test
    void aSlowAttachmentListIsStoppedByTheMemoryLimit() {
        assertRefusedCheaply(TOO_COMPLEX, HostilePdfs.slowAttachmentList());
    }

    /** Without a memory limit, so that only the time limit can stop it. */
    @Test
    void aSlowAttachmentListIsStoppedByTheTimeLimit() {
        byte[] pdf = HostilePdfs.slowAttachmentList();
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            long start = System.nanoTime();
            InvalidInvoiceFileException e = assertThrows(InvalidInvoiceFileException.class, () ->
                    PdfInvoiceExtractor.extract(pdf, new ReadingBudget(Long.MAX_VALUE, Duration.ofMillis(700))));
            long millis = (System.nanoTime() - start) / 1_000_000;
            assertEquals("Reading this file takes too long, so it was refused.", e.getMessage());
            assertTrue(millis < 3000, "stopped after " + millis + " ms");
        });
    }

    @Test
    void refusesEncryptedPdfsBeforeCreatingAKey() {
        String message = "Password-protected or encrypted PDFs are not accepted.";
        assertTrue(allocatedMb(message, HostilePdfs.encryptedWithHugeKey()) < 10);
        assertTrue(allocatedMb(message, HostilePdfs.damagedAndEncryptedWithHugeKey()) < 10);
    }

    @Test
    void refusesXmlThatNeedsTooMuchMemoryInAPdfAndAlone() {
        byte[] xml = HostilePdfs.xmlWithTooManyElements(CII);
        byte[] pdf = TestPdfs.withAttachment("factur-x.xml", xml);
        assertTrue(pdf.length < 20_000 && xml.length < 5 * 1024 * 1024, pdf.length + " and " + xml.length);
        assertRefusedCheaply(TOO_COMPLEX, pdf);
        assertRefusedCheaply(TOO_COMPLEX, xml);
    }

    @Test
    void readsALargeGenuinePdf() {
        byte[] pdf = TestPdfs.large(CII, 1500, 4_500_000);
        assertTrue(pdf.length > 4_500_000 && pdf.length < 5 * 1024 * 1024, "just below the upload limit: " + pdf.length);
        assertArrayEquals(CII, PdfInvoiceExtractor.extract(pdf));
    }

    @Test
    void damagedVersionsOfAGenuinePdfNeverCauseAnythingButAClearRefusal() {
        byte[] sample = Samples.bytes("valid-zugferd.pdf");
        for (int length = 5; length < sample.length; length += 97) {
            assertReadOrRefused(Arrays.copyOf(sample, length));
        }
        for (int position = 5; position < sample.length; position += 31) {
            byte[] damaged = sample.clone();
            damaged[position] ^= 0x15;
            assertReadOrRefused(damaged);
        }
    }

    @Test
    void afterManyRefusedFilesNormalOnesStillWork() {
        for (int i = 0; i < 20; i++) {
            assertThrows(InvalidInvoiceFileException.class,
                    () -> PdfInvoiceExtractor.extract(HostilePdfs.tableWithTwoBillionEmptyEntries()));
        }
        assertArrayEquals(CII, PdfInvoiceExtractor.extract(Samples.bytes("valid-zugferd.pdf")));
    }

    private static void assertReadOrRefused(byte[] pdf) {
        try {
            PdfInvoiceExtractor.extract(pdf);
        } catch (InvalidInvoiceFileException e) {
            assertTrue(e.getMessage().endsWith("."), e.getMessage());
        }
    }

    /** message null: any clear refusal is fine. */
    private static void assertRefusedCheaply(String message, byte[] file) {
        long usedMb = allocatedMb(message, file);
        assertTrue(usedMb <= MAX_MB, "used " + usedMb + " MB");
    }

    /** Reads the file as the app does, expects a refusal, and says how much memory was allocated for it. */
    private static long allocatedMb(String message, byte[] file) {
        ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        return assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            long before = threads.getCurrentThreadAllocatedBytes();
            InvalidInvoiceFileException e = assertThrows(InvalidInvoiceFileException.class, () -> READER.read(file));
            long usedMb = (threads.getCurrentThreadAllocatedBytes() - before) >> 20;
            if (message != null) {
                assertEquals(message, e.getMessage());
            }
            return usedMb;
        });
    }
}
