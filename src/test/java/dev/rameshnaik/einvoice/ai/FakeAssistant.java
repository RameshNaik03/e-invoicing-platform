package dev.rameshnaik.einvoice.ai;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Stands in for Claude in tests: answers at once, costs nothing, needs no key and always gives the same answer.
 * It records what it was sent, so tests can check what would have left the server.
 */
public class FakeAssistant implements AiAssistant {

    public static final String MODEL = "fake-model";

    public final List<String> explainedFacts = Collections.synchronizedList(new ArrayList<>());
    public final List<byte[]> readPdfs = Collections.synchronizedList(new ArrayList<>());
    public volatile boolean unavailable;

    /** What the AI "reads" from TestPdfs.PLAIN_PAGE: everything right except the seller's VAT ID. */
    public static InvoiceData plainPageAsRead() {
        return new InvoiceData("RE-2026-003", "2026-12-10", "2027-01-09", "Payable within 30 days.", "EUR",
                "PO-4711", "Muster Büro GmbH", "DE00000000I", "Beispiel Kunde AG",
                List.of(new InvoiceData.Line("1", "Desk lamp", "2", "45.00", "90.00"),
                        new InvoiceData.Line("2", "Paper, 5 boxes", "1", "30.00", "30.00")),
                List.of(new InvoiceData.Vat("S", "19", "120.00", "22.80")),
                new InvoiceData.Totals("120.00", "", "", "120.00", "22.80", "142.80", "", "142.80"),
                "The last character of the seller VAT ID is hard to read.");
    }

    public void reset() {
        explainedFacts.clear();
        readPdfs.clear();
        unavailable = false;
    }

    @Override
    public Answer<Explanation> explain(String invoiceFacts) {
        failIfUnavailable();
        explainedFacts.add(invoiceFacts);
        return new Answer<>(new Explanation("The VAT amount does not match 19% of the net total.",
                "Probably a typing mistake by the seller.", "Ask the seller for a corrected invoice."), MODEL);
    }

    @Override
    public Answer<InvoiceData> readPdf(byte[] pdf) {
        failIfUnavailable();
        readPdfs.add(pdf);
        return new Answer<>(plainPageAsRead(), MODEL);
    }

    private void failIfUnavailable() {
        if (unavailable) {
            throw new AiUnavailableException("The AI service is not reachable or busy right now. Try again in a minute.");
        }
    }
}
