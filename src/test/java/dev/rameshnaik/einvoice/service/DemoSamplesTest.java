package dev.rameshnaik.einvoice.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.rameshnaik.einvoice.Samples;
import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.parser.InvoiceReader;
import dev.rameshnaik.einvoice.service.DemoSamples.Kind;
import dev.rameshnaik.einvoice.validation.InvoiceValidator;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    void everySellerGivesExactlyTheIntendedProblemsWithCorrectAmountsAndDates() {
        LocalDate today = LocalDate.of(2026, 12, 26);
        Map<String, String> grossTotals = new LinkedHashMap<>();
        for (DemoSamples.Seller seller : DemoSamples.SELLERS) {
            Invoice correct = read(Kind.CORRECT, seller, today);
            assertEquals(List.of(), codesOf(correct), seller.name());
            assertEquals(List.of("BR-CO-17"), codesOf(read(Kind.WRONG_VAT, seller, today)), seller.name());
            assertEquals(List.of("BR-DE-15", "BR-CO-25"), codesOf(read(Kind.MISSING_FIELDS, seller, today)),
                    seller.name());

            assertEquals(seller.name(), correct.sellerName());
            assertEquals(seller.taxId(), correct.sellerTaxId());
            assertEquals(today, correct.issueDate());
            assertEquals(LocalDate.of(2027, 1, 25), correct.dueDate());
            grossTotals.put(seller.name(), correct.totals().gross().toPlainString());
        }
        // Worked out by hand: quantity x price, plus 19 % VAT rounded to the cent.
        assertEquals(Map.of("Muster Büro GmbH", "1190.00", "Beispiel Druck GmbH", "549.78",
                "Muster IT-Service GmbH", "3030.93", "Fantasie Reinigung GmbH", "974.61",
                "Probe Kaffee OHG", "337.37"), grossTotals);
    }

    @Test
    void theSellersTakeTurns() {
        Set<String> names = new HashSet<>();
        for (int i = 0; i < DemoSamples.SELLERS.size(); i++) {
            names.add(InvoiceReader.withDefaultParsers().read(DemoSamples.xml(Kind.CORRECT, "DEMO-1")).sellerName());
        }
        assertEquals(5, names.size(), names.toString());
    }

    private static Invoice read(Kind kind, DemoSamples.Seller seller, LocalDate today) {
        return InvoiceReader.withDefaultParsers().read(DemoSamples.xml(kind, "DEMO-1", seller, today));
    }

    private static List<String> codesOf(Invoice invoice) {
        return InvoiceValidator.withDefaultRules().validate(invoice).stream().map(Finding::code).toList();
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
