package dev.rameshnaik.einvoice.ai;

/**
 * What the app asks an AI to do. It only suggests: nothing it returns is saved as an invoice, a finding or a
 * decision without a person. ClaudeAssistant is the real one; the tests use a fake, so they need no key and
 * cost nothing.
 */
public interface AiAssistant {

    /** The answer and the model that wrote it, which is stored next to the answer. */
    record Answer<T>(T value, String model) {
    }

    /** Explains findings. Gets only the facts the app already extracted, never the file. */
    Answer<Explanation> explain(String invoiceFacts);

    /** Reads the invoice values from a PDF that has no invoice XML. */
    Answer<InvoiceData> readPdf(byte[] pdf);
}
