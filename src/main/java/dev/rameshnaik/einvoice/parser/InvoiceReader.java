package dev.rameshnaik.einvoice.parser;

import dev.rameshnaik.einvoice.domain.Invoice;
import java.util.List;
import org.w3c.dom.Element;

/**
 * The single entry point for uploaded files. A PDF (recognised by its content) first gives up its
 * embedded invoice XML. The XML is read once, then the matching parser maps it.
 */
public class InvoiceReader {

    private final List<InvoiceParser> parsers;

    public InvoiceReader(List<InvoiceParser> parsers) {
        this.parsers = List.copyOf(parsers);
    }

    public static InvoiceReader withDefaultParsers() {
        return new InvoiceReader(List.of(new XRechnungUblParser(), new CiiInvoiceParser()));
    }

    public Invoice read(byte[] file) {
        byte[] xml = PdfInvoiceExtractor.isPdf(file) ? PdfInvoiceExtractor.extract(file) : file;
        Element root = InvoiceXml.read(xml);
        for (InvoiceParser parser : parsers) {
            if (parser.supports(root)) {
                return parser.parse(root);
            }
        }
        throw new InvalidInvoiceFileException(
                "This is not a supported e-invoice. Only XRechnung files in UBL or CII format are supported so far.");
    }
}
