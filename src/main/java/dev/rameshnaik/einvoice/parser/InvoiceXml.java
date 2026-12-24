package dev.rameshnaik.einvoice.parser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/** Shared by every format: secure reading of untrusted XML, and small helpers to walk the tree. */
final class InvoiceXml {

    private static final Pattern DECIMAL = Pattern.compile("[+-]?(\\d{1,18}(\\.\\d{0,10})?|\\.\\d{1,10})");

    private InvoiceXml() {
    }

    /**
     * Uploaded files are untrusted. Forbidding DOCTYPE blocks XXE attacks, where an XML file
     * tricks the server into reading its own local files or calling other servers.
     */
    static Element read(byte[] file) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler());
            return builder.parse(new ByteArrayInputStream(file)).getDocumentElement();
        } catch (SAXException | IOException e) {
            throw new InvalidInvoiceFileException("The file is not valid XML.");
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("The secure XML parser is not available", e);
        }
    }

    /** A credit note reverses an invoice and needs its own rules, so it is refused for now. */
    static void rejectCreditNote(String typeCode) {
        if ("381".equals(typeCode)) {
            throw new InvalidInvoiceFileException("Credit notes (type code 381) are not supported yet.");
        }
    }

    static Element child(Element parent, String namespace, String name) {
        List<Element> found = children(parent, namespace, name);
        return found.isEmpty() ? null : found.get(0);
    }

    /** Direct children only, so the ID of a line is never mistaken for the ID of the invoice. */
    static List<Element> children(Element parent, String namespace, String name) {
        List<Element> result = new ArrayList<>();
        if (parent == null) {
            return result;
        }
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && namespace.equals(element.getNamespaceURI())
                    && name.equals(element.getLocalName())) {
                result.add(element);
            }
        }
        return result;
    }

    /** The trimmed text of an element, or null if the element is missing or empty. */
    static String text(Element element) {
        if (element == null) {
            return null;
        }
        String value = element.getTextContent().strip();
        return value.isEmpty() ? null : value;
    }

    /** A strict number check, so values such as 1E999999 cannot slow the server down. */
    static BigDecimal decimal(Element element) {
        String value = text(element);
        if (value == null) {
            return null;
        }
        if (!DECIMAL.matcher(value).matches()) {
            throw new InvalidInvoiceFileException(element.getLocalName() + " is not a valid number.");
        }
        return new BigDecimal(value);
    }

    static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
