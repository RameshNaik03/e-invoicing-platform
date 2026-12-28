package dev.rameshnaik.einvoice.parser;

import dev.rameshnaik.einvoice.domain.Invoice;
import java.util.List;
import org.w3c.dom.Element;

/**
 * The single entry point for uploaded files. A PDF (recognised by its content) first gives up its
 * embedded invoice XML. The XML is read once, then the matching parser maps it. One {@link ReadingBudget} covers all of
 * it, for PDF and plain XML files alike.
 */
public class InvoiceReader {

    static final int MAX_FILE_BYTES = 5 * 1024 * 1024;
    /**
     * Every line can add findings, so the lines decide how much work comes after reading. Not more than about 10,000 real
     * lines fit into 5 MB.
     */
    static final int MAX_LINES = 20_000;
    /** The same limit as in the form for AI drafts. The invoice list loads these texts for 100 invoices at once. */
    static final int MAX_TEXT = 500;

    private final List<InvoiceParser> parsers;

    public InvoiceReader(List<InvoiceParser> parsers) {
        this.parsers = List.copyOf(parsers);
    }

    public static InvoiceReader withDefaultParsers() {
        return new InvoiceReader(List.of(new XRechnungUblParser(), new CiiInvoiceParser()));
    }

    public Invoice read(byte[] file) {
        return read(file, new ReadingBudget());
    }

    Invoice read(byte[] file, ReadingBudget budget) {
        if (file.length > MAX_FILE_BYTES) {
            throw new InvalidInvoiceFileException("The file is larger than 5 MB.");
        }
        try {
            byte[] xml = PdfInvoiceExtractor.isPdf(file) ? PdfInvoiceExtractor.extract(file, budget) : file;
            Invoice invoice = parse(InvoiceXml.read(xml, budget));
            budget.check();
            if (invoice.lines().size() + invoice.vatBreakdown().size() > MAX_LINES) {
                throw new InvalidInvoiceFileException("The invoice has more than 20,000 lines, which is not supported.");
            }
            checkTexts(invoice);
            return invoice;
        } catch (StackOverflowError e) {
            // Something nested very deeply. The stack is free again here, and nothing outside this call was touched.
            throw ReadingBudget.tooComplex();
        }
    }

    /** Only the texts that are saved, or repeated in a finding. Others, such as payment terms, may be long. */
    private static void checkTexts(Invoice invoice) {
        checkText("The invoice number", invoice.number());
        checkText("The seller name", invoice.sellerName());
        checkText("The seller tax ID", invoice.sellerTaxId());
        checkText("The buyer name", invoice.buyerName());
        checkText("The currency", invoice.currency());
        invoice.lines().forEach(line -> checkText("A line number", line.id()));
    }

    private static void checkText(String field, String text) {
        if (text != null && text.length() > MAX_TEXT) {
            throw new InvalidInvoiceFileException(field + " is longer than " + MAX_TEXT + " characters.");
        }
    }

    private Invoice parse(Element root) {
        for (InvoiceParser parser : parsers) {
            if (parser.supports(root)) {
                return parser.parse(root);
            }
        }
        throw new InvalidInvoiceFileException(
                "This is not a supported e-invoice. Only XRechnung files in UBL or CII format are supported so far.");
    }
}
