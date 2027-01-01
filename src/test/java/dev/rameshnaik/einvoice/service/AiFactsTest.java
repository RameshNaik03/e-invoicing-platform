package dev.rameshnaik.einvoice.service;

import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.InvoiceFormat;
import dev.rameshnaik.einvoice.domain.InvoiceSource;
import dev.rameshnaik.einvoice.domain.InvoiceStatus;
import dev.rameshnaik.einvoice.persistence.StoredInvoice;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AiFactsTest {

    @Test
    void theAiIsToldWhenTheListIsShortened() {
        assertTrue(facts(9000).contains("Findings of the automatic check (1 of 9000, at least one of each kind):\n- LINE-01"));
        assertTrue(facts(1).contains("Findings of the automatic check:\n- LINE-01"));
    }

    private static String facts(int problems) {
        return AiHelpService.facts(new StoredInvoice(UUID.randomUUID(), "1", "S", "B", null, null, "EUR", null, null, null,
                InvoiceStatus.NEEDS_REVIEW, Instant.now(), List.of(Finding.error("LINE-01", "Line 1")), problems, "anna",
                null, null, null, InvoiceSource.XML, InvoiceFormat.UNKNOWN));
    }
}
