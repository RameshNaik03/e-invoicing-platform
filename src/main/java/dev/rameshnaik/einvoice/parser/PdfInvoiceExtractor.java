package dev.rameshnaik.einvoice.parser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.InflaterInputStream;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;

/**
 * Takes the invoice XML out of a ZUGFeRD / Factur-X / XRechnung PDF. The PDF is untrusted:
 * only the attachment list and the one invoice attachment are read. Pages, fonts, scripts,
 * links and other attachments are never opened. A {@link ReadingBudget} limits what this may cost.
 */
final class PdfInvoiceExtractor {

    static final int MAX_XML_BYTES = 5 * 1024 * 1024;
    private static final int MAX_TREE_DEPTH = 32;
    private static final int MAX_TREE_NODES = 2000; // nodes and their lists
    private static final Set<String> INVOICE_NAMES = Set.of("factur-x.xml", "zugferd-invoice.xml", "xrechnung.xml");
    private static final byte[] PDF_START = "%PDF-".getBytes(StandardCharsets.US_ASCII);

    private PdfInvoiceExtractor() {
    }

    /** Decided by the content, never by the file name. */
    static boolean isPdf(byte[] file) {
        return file.length >= PDF_START.length
                && Arrays.equals(file, 0, PDF_START.length, PDF_START, 0, PDF_START.length);
    }

    static byte[] extract(byte[] pdf) {
        return extract(pdf, new ReadingBudget());
    }

    static byte[] extract(byte[] pdf, ReadingBudget budget) {
        try (PDDocument document = new BoundedPdfParser(pdf, budget).parse()) {
            if (document.isEncrypted()) {
                throw encrypted();
            }
            return readLimited(invoiceAttachment(document.getDocumentCatalog().getCOSObject(), budget), budget);
        } catch (InvalidPasswordException e) {
            throw encrypted();
        } catch (InvalidInvoiceFileException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            // PDFBox can throw unchecked exceptions on malformed files. They are the file's fault, not ours.
            throw new InvalidInvoiceFileException("The PDF file is damaged or cannot be read.");
        }
    }

    private static COSStream invoiceAttachment(COSDictionary catalog, ReadingBudget budget) {
        COSDictionary names = dictionary(catalog.getDictionaryObject(COSName.NAMES));
        COSDictionary tree = names == null ? null : dictionary(names.getDictionaryObject(COSName.EMBEDDED_FILES));
        List<COSDictionary> found = new ArrayList<>();
        collect(tree, 0, Collections.newSetFromMap(new IdentityHashMap<>()), found, budget);
        if (found.isEmpty()) {
            throw new PdfWithoutInvoiceDataException("This PDF contains no ZUGFeRD, Factur-X or XRechnung invoice XML "
                    + "(an attachment named factur-x.xml, zugferd-invoice.xml or xrechnung.xml).");
        }
        if (found.size() > 1) {
            throw new InvalidInvoiceFileException(
                    "This PDF contains more than one invoice XML, so it is not clear which one counts.");
        }
        COSDictionary embedded = dictionary(found.get(0).getDictionaryObject(COSName.EF));
        COSBase stream = embedded == null ? null : embedded.getDictionaryObject(COSName.UF);
        if (!(stream instanceof COSStream) && embedded != null) {
            stream = embedded.getDictionaryObject(COSName.F);
        }
        if (!(stream instanceof COSStream xml)) {
            throw new InvalidInvoiceFileException("The invoice XML attachment in the PDF has no content.");
        }
        return xml;
    }

    /**
     * Walks the attachment name tree. The tree comes from the file, so a loop or a very deep
     * tree is refused instead of running forever or overflowing the stack. So is a list that several nodes share: a
     * thousand nodes with one list of 100,000 entries would be 100 million entries. Once loaded, the tree is walked
     * without reading, so this method has to ask the budget itself.
     */
    private static void collect(COSDictionary node, int depth, Set<COSBase> visited, List<COSDictionary> found,
                                ReadingBudget budget) {
        if (node == null) {
            return;
        }
        if (depth > MAX_TREE_DEPTH || visited.size() >= MAX_TREE_NODES || !visited.add(node)) {
            throw brokenTree();
        }
        if (node.getDictionaryObject(COSName.KIDS) instanceof COSArray kids) {
            if (!visited.add(kids)) {
                throw brokenTree();
            }
            for (int i = 0; i < kids.size(); i++) {
                budget.check();
                collect(dictionary(kids.getObject(i)), depth + 1, visited, found, budget);
            }
        }
        if (node.getDictionaryObject(COSName.NAMES) instanceof COSArray entries) {
            if (!visited.add(entries)) {
                throw brokenTree();
            }
            for (int i = 0; i + 1 < entries.size(); i += 2) {
                budget.check();
                if (entries.getObject(i + 1) instanceof COSDictionary spec && isInvoiceName(entries.getObject(i), spec)) {
                    found.add(spec);
                }
            }
        }
    }

    private static InvalidInvoiceFileException brokenTree() {
        return new InvalidInvoiceFileException("The attachment list of the PDF contains a loop or is nested too deeply.");
    }

    private static boolean isInvoiceName(COSBase key, COSDictionary spec) {
        return isInvoiceName(key instanceof COSString string ? string.getString() : null)
                || isInvoiceName(spec.getString(COSName.UF))
                || isInvoiceName(spec.getString(COSName.F));
    }

    private static boolean isInvoiceName(String name) {
        return name != null && INVOICE_NAMES.contains(name.strip().toLowerCase(Locale.ROOT));
    }

    /**
     * Reads the raw bytes and decompresses them here, so reading stops at the limit. A small
     * compressed stream can unpack to gigabytes (a "zip bomb").
     */
    private static byte[] readLimited(COSStream stream, ReadingBudget budget) throws IOException {
        boolean flate = usesFlate(stream);
        try (InputStream raw = stream.createRawInputStream();
             InputStream in = budget.limit(flate ? new InflaterInputStream(raw) : raw)) {
            byte[] data = in.readNBytes(MAX_XML_BYTES + 1);
            if (data.length > MAX_XML_BYTES) {
                throw new InvalidInvoiceFileException("The invoice XML in the PDF is larger than 5 MB.");
            }
            return data;
        }
    }

    /** Only no compression or plain FlateDecode, which is what ZUGFeRD and Factur-X files use. */
    private static boolean usesFlate(COSStream stream) {
        COSBase filter = stream.getDictionaryObject(COSName.FILTER);
        if (filter == null) {
            return false;
        }
        if (filter instanceof COSArray array && array.size() == 1) {
            filter = array.getObject(0);
        }
        COSBase params = stream.getDictionaryObject(COSName.DECODE_PARMS);
        if (params instanceof COSArray array && array.size() == 1) {
            params = array.getObject(0);
        }
        boolean predictor = params instanceof COSDictionary dict && dict.getInt(COSName.PREDICTOR, 1) > 1;
        if (!COSName.FLATE_DECODE.equals(filter) || predictor) {
            throw new InvalidInvoiceFileException("The invoice XML in the PDF is compressed in a way that is not supported.");
        }
        return true;
    }

    private static COSDictionary dictionary(COSBase value) {
        return value instanceof COSDictionary dictionary ? dictionary : null;
    }

    static InvalidInvoiceFileException encrypted() {
        return new InvalidInvoiceFileException("Password-protected or encrypted PDFs are not accepted.");
    }
}
