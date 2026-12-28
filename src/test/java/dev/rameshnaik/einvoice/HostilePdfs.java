package dev.rameshnaik.einvoice;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/** Files written by hand to cost the server far more memory or time than their size suggests. */
public final class HostilePdfs {

    private static final String CATALOG = "1 0 obj\n<</Type/Catalog/Pages 2 0 R>>\nendobj\n"
            + "2 0 obj\n<</Type/Pages/Kids[]/Count 0>>\nendobj\n";

    private HostilePdfs() {
    }

    /** The attack of the audit (SEC-02): a 0.6 MB file whose cross-reference table unpacks to 600 MB of zeros. */
    public static byte[] tableThatUnpacksTo600Mb() {
        return withTable("/Size 4/W[1 2 1]/Filter/FlateDecode", zipped(new byte[1 << 20], 600));
    }

    /** Less than 1 KB, nothing compressed: a table that claims two billion entries of zero bytes each. */
    public static byte[] tableWithTwoBillionEmptyEntries() {
        return withTable("/Size 2000000000/W[0 0 0]", bytes("x"));
    }

    /** 40 million table entries of one byte each. */
    public static byte[] tableWith40MillionEntries() {
        byte[] ones = new byte[1 << 20];
        Arrays.fill(ones, (byte) 1);
        return withTable("/Size 40000000/W[0 1 0]/Filter/FlateDecode", zipped(ones, 40));
    }

    /** A table row of 250 MB, which a reader allocates before it reads anything. */
    public static byte[] tableWithHugeRows() {
        return withTable("/Size 4/W[1 2 1]/Filter/FlateDecode/DecodeParms<</Predictor 12/Columns 250000000>>",
                zipped(new byte[100], 1));
    }

    /** Nothing compressed: 4.8 MB of empty lists, which need about fifty times as much memory once read. */
    public static byte[] attachmentListOfEmptyLists() {
        return bytes("%PDF-1.4\n1 0 obj\n<</Type/Catalog/Pages 2 0 R/Names<</EmbeddedFiles<</Names["
                + "[]".repeat(2_400_000) + "]>>>>>>\nendobj\n2 0 obj\n<</Type/Pages/Kids[]/Count 0>>\nendobj\n"
                + "trailer\n<</Root 1 0 R>>\n%%EOF");
    }

    /** A damaged PDF with 1.2 million wrong entries in its page list, slow to repair one by one. */
    public static byte[] pageListThatIsSlowToRepair() {
        return bytes("%PDF-1.4\n1 0 obj\n<</Type/Catalog/Pages 2 0 R>>\nendobj\n2 0 obj\n<</Type/Pages/Kids["
                + "1 ".repeat(1_200_000) + "]>>\nendobj\ntrailer\n<</Root 1 0 R>>\n%%EOF");
    }

    /** A damaged PDF with page groups nested 20,000 deep. */
    public static byte[] deeplyNestedPages() {
        int last = 20_000;
        StringBuilder pdf = new StringBuilder("%PDF-1.4\n1 0 obj\n<</Type/Catalog/Pages 2 0 R>>\nendobj\n");
        for (int i = 2; i < last; i++) {
            pdf.append(i).append(" 0 obj\n<</Type/Pages/Count 1/Kids[").append(i + 1).append(" 0 R]>>\nendobj\n");
        }
        return bytes(pdf.append(last).append(" 0 obj\n<</Type/Page>>\nendobj\ntrailer\n<</Root 1 0 R>>\n%%EOF").toString());
    }

    /**
     * 990 nodes of the attachment tree that all use the same list. With 100,000 matching entries that would be 50
     * million attachments. The nodes are written inline, so nothing is read from the file while they are walked.
     */
    public static byte[] nodesSharingOneAttachmentList() {
        return withTree("<</Kids[" + "<</Names 3 0 R>>".repeat(990) + "]>>", "[" + "0 4 0 R ".repeat(100_000) + "]",
                "<</F(factur-x.xml)>>");
    }

    /** The same trick with the list of child nodes. */
    public static byte[] nodesSharingOneListOfChildren() {
        return withTree("<</Kids[" + "<</Kids 3 0 R>>".repeat(990) + "]>>", "[" + "0 ".repeat(200_000) + "]", "null");
    }

    /** One honest list, but with 400,000 entries whose names are long: slow to go through. */
    public static byte[] slowAttachmentList() {
        return withTree("<</Names 3 0 R>>", "[" + "0 4 0 R ".repeat(400_000) + "]", "<</F(" + "x".repeat(2000) + ")>>");
    }

    /** Encrypted, with a key of 256 MB according to the file. */
    public static byte[] encryptedWithHugeKey() {
        return classic(ENCRYPTED, CATALOG_ONLY, EMPTY_PAGES, hugeKey(), "<</Producer(x)>>");
    }

    /** The same without a cross-reference table, so that PDFBox repairs it and takes another way to the key. */
    public static byte[] damagedAndEncryptedWithHugeKey() {
        String pdf = new String(encryptedWithHugeKey(), StandardCharsets.ISO_8859_1);
        return bytes(pdf.substring(0, pdf.indexOf("xref\n0 ")) + pdf.substring(pdf.indexOf("trailer"),
                pdf.indexOf("startxref")) + "%%EOF");
    }

    private static final String CATALOG_ONLY = "<</Type/Catalog/Pages 2 0 R>>";
    private static final String EMPTY_PAGES = "<</Type/Pages/Kids[]/Count 0>>";
    private static final String ENCRYPTED = "/Info 4 0 R/ID[<00><00>]/Encrypt 3 0 R";

    private static String hugeKey() {
        String zeros = "00".repeat(32);
        return "<</Filter/Standard/V 2/R 2/Length 2147483640/P 0/O<" + zeros + ">/U<" + zeros + ">>>";
    }

    private static byte[] withTree(String tree, String object3, String object4) {
        return classic("", "<</Type/Catalog/Pages 2 0 R/Names<</EmbeddedFiles" + tree + ">>>>", EMPTY_PAGES, object3,
                object4);
    }

    /** A well-formed PDF with these objects, the first one being the catalog. */
    private static byte[] classic(String trailer, String... objects) {
        StringBuilder pdf = new StringBuilder("%PDF-1.4\n");
        StringBuilder table = new StringBuilder("0000000000 65535 f \n");
        for (int i = 0; i < objects.length; i++) {
            table.append(String.format("%010d 00000 n \n", pdf.length()));
            pdf.append(i + 1).append(" 0 obj\n").append(objects[i]).append("\nendobj\n");
        }
        int start = pdf.length();
        int size = objects.length + 1;
        return bytes(pdf.append("xref\n0 ").append(size).append('\n').append(table).append("trailer\n<</Size ")
                .append(size).append("/Root 1 0 R").append(trailer).append(">>\nstartxref\n").append(start)
                .append("\n%%EOF").toString());
    }

    /** A PDF whose cross-reference table is a stream with the given settings and content. */
    public static byte[] withTable(String settings, byte[] content) {
        byte[] start = bytes("%PDF-1.5\n" + CATALOG);
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        pdf.writeBytes(start);
        pdf.writeBytes(bytes("3 0 obj\n<</Type/XRef/Root 1 0 R" + settings + "/Length " + content.length
                + ">>\nstream\n"));
        pdf.writeBytes(content);
        pdf.writeBytes(bytes("\nendstream\nendobj\nstartxref\n" + start.length + "\n%%EOF"));
        return pdf.toByteArray();
    }

    public static byte[] zipped(byte[] block, int times) {
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        try (DeflaterOutputStream out = new DeflaterOutputStream(packed, new Deflater(9), 65_536)) {
            for (int i = 0; i < times; i++) {
                out.write(block);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return packed.toByteArray();
    }

    /** An invoice of almost 5 MB with half a million tiny elements. Zipped inside a PDF it has only a few KB. */
    public static byte[] xmlWithTooManyElements(byte[] invoice) {
        return withExtra(invoice, "<a b=\"\"/>".repeat(500_000));
    }

    /** Puts extra elements before the end tag of the invoice. */
    public static byte[] withExtra(byte[] invoice, String extra) {
        String xml = new String(invoice, StandardCharsets.UTF_8);
        int end = xml.lastIndexOf("</");
        return (xml.substring(0, end) + extra + xml.substring(end)).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }
}
