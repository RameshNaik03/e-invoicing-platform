package dev.rameshnaik.einvoice.parser;

import dev.rameshnaik.einvoice.domain.Invoice;
import java.util.List;
import org.w3c.dom.Element;

/** The single entry point for uploaded files: reads the XML once, then lets the matching parser map it. */
public class InvoiceReader {

    private final List<InvoiceParser> parsers;

    public InvoiceReader(List<InvoiceParser> parsers) {
        this.parsers = List.copyOf(parsers);
    }

    public static InvoiceReader withDefaultParsers() {
        return new InvoiceReader(List.of(new XRechnungUblParser(), new CiiInvoiceParser()));
    }

    public Invoice read(byte[] file) {
        Element root = InvoiceXml.read(file);
        for (InvoiceParser parser : parsers) {
            if (parser.supports(root)) {
                return parser.parse(root);
            }
        }
        throw new InvalidInvoiceFileException(
                "This is not a supported e-invoice. Only XRechnung files in UBL or CII format are supported so far.");
    }
}
