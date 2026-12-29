package dev.rameshnaik.einvoice;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/** Builds PDFs for tests in memory, so every test shows exactly what its PDF contains. */
public final class TestPdfs {

    /** The text on the page of the sample PDF. The XML attachment is what counts, not this page. */
    public static final List<String> SAMPLE_PAGE = List.of(
            "INVOICE RE-2026-001",
            "Invented companies and data, for testing only.",
            "",
            "Seller: Muster Büro GmbH, VAT ID DE000000001",
            "Buyer: Beispiel Kunde AG, buyer reference PO-4711",
            "Issue date: 2026-12-01      Due date: 2026-12-31",
            "",
            "1   Office chair      4 x 250.00 EUR      1000.00 EUR",
            "",
            "Total without VAT:     1000.00 EUR",
            "VAT 19%:                190.00 EUR",
            "Total with VAT:        1190.00 EUR",
            "",
            "The machine-readable invoice is attached as factur-x.xml (ZUGFeRD / Factur-X, profile XRECHNUNG).");

    /** A plain PDF invoice: only a printed page, no invoice XML. Its values add up. */
    public static final List<String> PLAIN_PAGE = List.of(
            "INVOICE RE-2026-003",
            "Invented companies and data, for testing only.",
            "",
            "Seller: Muster Büro GmbH, VAT ID DE000000001",
            "Buyer: Beispiel Kunde AG, buyer reference PO-4711",
            "Issue date: 2026-12-10      Due date: 2027-01-09",
            "",
            "1   Desk lamp         2 x 45.00 EUR        90.00 EUR",
            "2   Paper, 5 boxes    1 x 30.00 EUR        30.00 EUR",
            "",
            "Total without VAT:      120.00 EUR",
            "VAT 19%:                 22.80 EUR",
            "Total with VAT:         142.80 EUR",
            "",
            "Payable within 30 days.");

    private TestPdfs() {
    }

    /** A PDF with only printed text and no attachment, like most PDF invoices today. */
    public static byte[] plain(List<String> lines) {
        try (PDDocument document = page(lines)) {
            return save(document);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** One attachment, compressed with FlateDecode like a real ZUGFeRD file. */
    public static byte[] withAttachment(String name, byte[] content) {
        return withAttachments(Map.of(name, content), COSName.FLATE_DECODE);
    }

    /** A genuine but large ZUGFeRD PDF: many pages, and a second attachment that cannot be compressed. */
    public static byte[] large(byte[] xml, int pages, int extraBytes) {
        try (PDDocument document = page(SAMPLE_PAGE)) {
            for (int i = 1; i < pages; i++) {
                document.addPage(new PDPage(PDRectangle.A4));
            }
            byte[] scan = new byte[extraBytes];
            new Random(1).nextBytes(scan);
            Map<String, byte[]> attachments = new LinkedHashMap<>();
            attachments.put("factur-x.xml", xml);
            attachments.put("scan.bin", scan);
            attach(document, attachments, COSName.FLATE_DECODE);
            return save(document);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Attachments in the given order, each stored with the given filter (null for none). */
    public static byte[] withAttachments(Map<String, byte[]> attachments, COSName filter) {
        try (PDDocument document = page(SAMPLE_PAGE)) {
            attach(document, attachments, filter);
            return save(document);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A PDF with the invoice attached, then encrypted. An empty user password opens without asking. */
    public static byte[] encrypted(byte[] xml, String ownerPassword, String userPassword) {
        try (PDDocument document = page(SAMPLE_PAGE)) {
            attach(document, Map.of("factur-x.xml", xml), COSName.FLATE_DECODE);
            StandardProtectionPolicy policy = new StandardProtectionPolicy(ownerPassword, userPassword,
                    new AccessPermission());
            policy.setEncryptionKeyLength(128);
            document.protect(policy);
            return save(document);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The attachment name tree as given, for loop and depth tests. */
    public static byte[] withEmbeddedFilesTree(COSDictionary tree) {
        try (PDDocument document = page(List.of("Attachment tree test"))) {
            COSDictionary names = new COSDictionary();
            names.setItem(COSName.EMBEDDED_FILES, tree);
            document.getDocumentCatalog().getCOSObject().setItem(COSName.NAMES, names);
            return save(document);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A page with one line of Helvetica text per entry. */
    public static PDDocument page(List<String> lines) throws IOException {
        PDDocument document = new PDDocument();
        PDPage page = new PDPage(PDRectangle.A4);
        document.addPage(page);
        try (PDPageContentStream text = new PDPageContentStream(document, page)) {
            text.beginText();
            text.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
            text.setLeading(16);
            text.newLineAtOffset(56, 780);
            for (String line : lines) {
                text.showText(line);
                text.newLine();
            }
            text.endText();
        }
        return document;
    }

    private static void attach(PDDocument document, Map<String, byte[]> attachments, COSName filter)
            throws IOException {
        Map<String, PDComplexFileSpecification> specs = new LinkedHashMap<>();
        COSArray associatedFiles = new COSArray();
        for (Map.Entry<String, byte[]> attachment : attachments.entrySet()) {
            byte[] content = attachment.getValue();
            PDEmbeddedFile file = filter == null
                    ? new PDEmbeddedFile(document, new ByteArrayInputStream(content))
                    : new PDEmbeddedFile(document, new ByteArrayInputStream(content), filter);
            file.setSubtype("text/xml");
            file.setSize(content.length);
            PDComplexFileSpecification spec = new PDComplexFileSpecification();
            spec.setFile(attachment.getKey());
            spec.setFileUnicode(attachment.getKey());
            spec.setEmbeddedFile(file);
            spec.setEmbeddedFileUnicode(file);
            spec.getCOSObject().setName(COSName.getPDFName("AFRelationship"), "Alternative");
            specs.put(attachment.getKey(), spec);
            associatedFiles.add(spec);
        }
        PDEmbeddedFilesNameTreeNode tree = new PDEmbeddedFilesNameTreeNode();
        tree.setNames(specs);
        PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
        names.setEmbeddedFiles(tree);
        document.getDocumentCatalog().setNames(names);
        document.getDocumentCatalog().getCOSObject().setItem(COSName.getPDFName("AF"), associatedFiles);
    }

    private static byte[] save(PDDocument document) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }
}
