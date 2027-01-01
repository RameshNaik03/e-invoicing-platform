package dev.rameshnaik.einvoice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.rameshnaik.einvoice.ai.FakeAssistant;
import dev.rameshnaik.einvoice.ai.InvoiceData;
import dev.rameshnaik.einvoice.domain.ActionRefusedException;
import dev.rameshnaik.einvoice.domain.Finding;
import dev.rameshnaik.einvoice.domain.Invoice;
import dev.rameshnaik.einvoice.domain.InvoiceSource;
import dev.rameshnaik.einvoice.validation.InvoiceValidator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class InvoiceDataConverterTest {

    private static final InvoiceData READ = FakeAssistant.plainPageAsRead();

    @Test
    void convertsConfirmedValuesIntoAnInvoiceThatPassesTheRules() {
        Invoice invoice = InvoiceDataConverter.toInvoice(READ);

        assertEquals("RE-2026-003", invoice.number());
        assertEquals(LocalDate.of(2027, 1, 9), invoice.dueDate());
        assertEquals(new BigDecimal("142.80"), invoice.totals().gross());
        assertEquals(BigDecimal.ZERO, invoice.totals().allowances(), "an empty discount means none");
        assertEquals(BigDecimal.ONE, invoice.lines().get(0).baseQuantity());
        assertEquals(List.of(), InvoiceValidator.withDefaultRules().validate(invoice, InvoiceSource.AI_CONFIRMED));
    }

    @Test
    void neverFixesAWrongValueSoTheRulesStillFindIt() {
        InvoiceData wrong = withTotals(new InvoiceData.Totals("120.00", "", "", "120.00", "22.80", "150.00", "", "150.00"));

        List<Finding> findings = InvoiceValidator.withDefaultRules().validate(InvoiceDataConverter.toInvoice(wrong), InvoiceSource.AI_CONFIRMED);

        assertEquals("BR-CO-15", findings.get(0).code());
    }

    @Test
    void anEmptyVatRateBecomesAFindingNotACrash() {
        InvoiceData noRate = new InvoiceData(READ.number(), READ.issueDate(), READ.dueDate(), READ.paymentTerms(),
                READ.currency(), READ.buyerReference(), READ.sellerName(), READ.sellerTaxId(), READ.buyerName(),
                READ.lines(), List.of(new InvoiceData.Vat("S", "", "120.00", "22.80")), READ.totals(), READ.notes());

        List<Finding> findings = InvoiceValidator.withDefaultRules().validate(InvoiceDataConverter.toInvoice(noRate), InvoiceSource.AI_CONFIRMED);

        assertEquals(List.of("VAT-02"), findings.stream().map(finding -> finding.code()).toList());
        assertEquals("A VAT breakdown entry has no rate.", findings.get(0).message());
    }

    @Test
    void emptyValuesMeanNotOnTheInvoice() {
        InvoiceData noDueDate = new InvoiceData(READ.number(), READ.issueDate(), "  ", READ.paymentTerms(),
                READ.currency(), "", READ.sellerName(), READ.sellerTaxId(), READ.buyerName(), READ.lines(),
                READ.vatBreakdown(), READ.totals(), READ.notes());

        Invoice invoice = InvoiceDataConverter.toInvoice(noDueDate);

        assertNull(invoice.dueDate());
        assertNull(invoice.buyerReference());
    }

    @Test
    void refusesUnclearValuesWithTheFieldName() {
        assertRefused("Total with VAT: '1.190,00' is not a number. Write it with a dot and no thousands separator, "
                + "for example 1190.00.",
                withTotals(new InvoiceData.Totals("120.00", "", "", "120.00", "22.80", "1.190,00", "", "142.80")));
        assertRefused("Issue date: '10.12.2026' is not a date. Write it as YYYY-MM-DD, for example 2026-12-31.",
                new InvoiceData(READ.number(), "10.12.2026", READ.dueDate(), READ.paymentTerms(), READ.currency(),
                        READ.buyerReference(), READ.sellerName(), READ.sellerTaxId(), READ.buyerName(), READ.lines(),
                        READ.vatBreakdown(), READ.totals(), READ.notes()));
        assertRefused("Currency must be a three-letter code such as EUR, not '€'.",
                new InvoiceData(READ.number(), READ.issueDate(), READ.dueDate(), READ.paymentTerms(), "€",
                        READ.buyerReference(), READ.sellerName(), READ.sellerTaxId(), READ.buyerName(), READ.lines(),
                        READ.vatBreakdown(), READ.totals(), READ.notes()));
        assertRefused("Line 2 quantity: 'two' is not a number. Write it with a dot and no thousands separator, "
                + "for example 1190.00.",
                new InvoiceData(READ.number(), READ.issueDate(), READ.dueDate(), READ.paymentTerms(), READ.currency(),
                        READ.buyerReference(), READ.sellerName(), READ.sellerTaxId(), READ.buyerName(),
                        List.of(READ.lines().get(0), new InvoiceData.Line("2", "Paper", "two", "30.00", "30.00")),
                        READ.vatBreakdown(), READ.totals(), READ.notes()));
        assertRefused("The invoice values are missing.", null);
    }

    @Test
    void listsWhatThePersonChangedAndIgnoresSpacesAtTheEnds() {
        InvoiceData confirmed = new InvoiceData(" RE-2026-003 ", READ.issueDate(), READ.dueDate(),
                READ.paymentTerms(), READ.currency(), READ.buyerReference(), READ.sellerName(), "DE000000001",
                READ.buyerName(), List.of(READ.lines().get(0)), READ.vatBreakdown(), READ.totals(), "checked");

        List<String> changed = InvoiceDataConverter.changedFields(READ, confirmed);

        assertEquals(List.of("sellerTaxId", "lines[2].id", "lines[2].itemName", "lines[2].quantity",
                "lines[2].unitPrice", "lines[2].netAmount"), changed, "the notes are not a value of the invoice");
    }

    @Test
    void nothingChangedWhenThePersonConfirmsAsRead() {
        assertEquals(List.of(), InvoiceDataConverter.changedFields(READ, READ));
    }

    private static InvoiceData withTotals(InvoiceData.Totals totals) {
        return new InvoiceData(READ.number(), READ.issueDate(), READ.dueDate(), READ.paymentTerms(), READ.currency(),
                READ.buyerReference(), READ.sellerName(), READ.sellerTaxId(), READ.buyerName(), READ.lines(),
                READ.vatBreakdown(), totals, READ.notes());
    }

    private static void assertRefused(String message, InvoiceData data) {
        ActionRefusedException e = assertThrows(ActionRefusedException.class, () -> InvoiceDataConverter.toInvoice(data));
        assertEquals(ActionRefusedException.Reason.INVALID_INPUT, e.reason());
        assertEquals(message, e.getMessage());
    }
}
