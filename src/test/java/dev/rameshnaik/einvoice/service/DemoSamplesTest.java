package dev.rameshnaik.einvoice.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.rameshnaik.einvoice.Samples;
import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.parser.InvoiceReader;
import dev.rameshnaik.einvoice.service.DemoSamples.Kind;
import dev.rameshnaik.einvoice.validation.InvoiceValidator;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class DemoSamplesTest {

    @Test
    void theTemplateIsTheValidSample() throws Exception {
        try (var in = DemoSamples.class.getResourceAsStream("/demo/sample-invoice.xml")) {
            assertArrayEquals(Samples.bytes("valid.xml"), in.readAllBytes());
        }
    }

    @Test
    void eachKindHasItsNumberAndExactlyTheIntendedProblems() {
        assertEquals(List.of(), codes(Kind.CORRECT));
        assertEquals(List.of("BR-CO-17"), codes(Kind.WRONG_VAT));
        assertEquals(List.of("BR-DE-15", "BR-CO-25"), codes(Kind.MISSING_FIELDS));
    }

    @Test
    void theLimitMessageRoundsTheWaitUp() {
        assertEquals("The demo can create 60 sample invoices per hour, for all visitors together. Try again in "
                        + "2 minutes. You can still open the existing invoices.",
                new DemoLimitException(60, Duration.ofSeconds(61)).getMessage());
    }

    private static List<String> codes(Kind kind) {
        var invoice = InvoiceReader.withDefaultParsers().read(DemoSamples.xml(kind, "DEMO-1"));
        assertEquals("DEMO-1", invoice.number());
        return InvoiceValidator.withDefaultRules().validate(invoice).stream().map(Finding::code).toList();
    }
}
