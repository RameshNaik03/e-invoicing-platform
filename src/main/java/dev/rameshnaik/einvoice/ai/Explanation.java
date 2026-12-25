package dev.rameshnaik.einvoice.ai;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;

/** The AI's explanation of an invoice's findings, in three short parts. The structured output of the AI. */
public record Explanation(
        @JsonPropertyDescription("What is wrong with the invoice, in one to three plain sentences.")
        String whatIsWrong,
        @JsonPropertyDescription("The most likely cause, in one or two sentences. Say so if it is only a guess.")
        String likelyCause,
        @JsonPropertyDescription("What the accountant should do next, for example what to ask the seller.")
        String whatToDo) {
}
