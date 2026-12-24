package dev.rameshnaik.einvoice.parser;

import dev.rameshnaik.einvoice.domain.Invoice;
import org.w3c.dom.Element;

/** Turns one XML format into an Invoice. To add a format, write a new parser and register it in InvoiceReader. */
public interface InvoiceParser {

    /** True if this parser understands a document with this root element. */
    boolean supports(Element root);

    /** Reads an XML tree that was already read securely. Throws InvalidInvoiceFileException if it is not this format. */
    Invoice parse(Element root);

    /** Reads the file securely and parses it. The app uses InvoiceReader, which picks the parser. */
    default Invoice parse(byte[] file) {
        return parse(InvoiceXml.read(file));
    }
}
