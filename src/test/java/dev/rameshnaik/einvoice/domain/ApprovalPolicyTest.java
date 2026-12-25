package dev.rameshnaik.einvoice.domain;

import static dev.rameshnaik.einvoice.domain.ApprovalPolicy.Decision.APPROVE;
import static dev.rameshnaik.einvoice.domain.ApprovalPolicy.Decision.REJECT;
import static dev.rameshnaik.einvoice.domain.InvoiceStatus.APPROVED;
import static dev.rameshnaik.einvoice.domain.InvoiceStatus.NEEDS_REVIEW;
import static dev.rameshnaik.einvoice.domain.InvoiceStatus.READY_FOR_APPROVAL;
import static dev.rameshnaik.einvoice.domain.InvoiceStatus.REJECTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.rameshnaik.einvoice.domain.ActionRefusedException.Reason;
import dev.rameshnaik.einvoice.domain.ApprovalPolicy.Decision;
import org.junit.jupiter.api.Test;

class ApprovalPolicyTest {

    private static final String UPLOADER = "anna";
    private static final String APPROVER = "ben";

    @Test
    void approvesAReadyInvoiceWithoutAComment() {
        assertEquals(APPROVED, ApprovalPolicy.decide(READY_FOR_APPROVAL, UPLOADER, APPROVER, APPROVE, null));
        assertEquals(APPROVED, ApprovalPolicy.decide(READY_FOR_APPROVAL, UPLOADER, APPROVER, APPROVE, "Looks good"));
    }

    @Test
    void rejectsWithAReason() {
        assertEquals(REJECTED, ApprovalPolicy.decide(READY_FOR_APPROVAL, UPLOADER, APPROVER, REJECT, "Wrong buyer"));
        assertEquals(REJECTED, ApprovalPolicy.decide(NEEDS_REVIEW, UPLOADER, APPROVER, REJECT, "VAT is wrong"));
    }

    @Test
    void rejectingAlwaysNeedsAReason() {
        assertRefused(Reason.INVALID_INPUT, "A reason is required to reject an invoice.",
                READY_FOR_APPROVAL, APPROVER, REJECT, null);
        assertRefused(Reason.INVALID_INPUT, "A reason is required to reject an invoice.",
                NEEDS_REVIEW, APPROVER, REJECT, "   ");
    }

    @Test
    void approvingAnInvoiceWithProblemsNeedsAComment() {
        assertRefused(Reason.INVALID_INPUT,
                "This invoice has problems. Write a comment that explains why you approve it anyway.",
                NEEDS_REVIEW, APPROVER, APPROVE, null);
        assertRefused(Reason.INVALID_INPUT,
                "This invoice has problems. Write a comment that explains why you approve it anyway.",
                NEEDS_REVIEW, APPROVER, APPROVE, "");
        assertEquals(APPROVED, ApprovalPolicy.decide(NEEDS_REVIEW, UPLOADER, APPROVER, APPROVE,
                "Seller confirmed the VAT by phone"));
    }

    @Test
    void nobodyDecidesOnAnInvoiceTheyUploaded() {
        for (Decision decision : Decision.values()) {
            assertRefused(Reason.FORBIDDEN, "You uploaded this invoice, so another approver must decide on it.",
                    READY_FOR_APPROVAL, UPLOADER, decision, "comment");
        }
    }

    @Test
    void invoicesFromBeforeLoginsHaveNoUploaderAndCanBeDecided() {
        assertEquals(APPROVED, ApprovalPolicy.decide(READY_FOR_APPROVAL, null, APPROVER, APPROVE, null));
    }

    @Test
    void aDecisionIsFinal() {
        for (InvoiceStatus decided : new InvoiceStatus[] {APPROVED, REJECTED}) {
            for (Decision decision : Decision.values()) {
                assertRefused(Reason.CONFLICT,
                        "This invoice was already decided (" + decided + "). A decision cannot be changed.",
                        decided, APPROVER, decision, "comment");
            }
        }
    }

    @Test
    void limitsTheCommentLength() {
        String tooLong = "x".repeat(ApprovalPolicy.MAX_COMMENT_LENGTH + 1);
        assertRefused(Reason.INVALID_INPUT, "The comment is too long (at most 1000 characters).",
                READY_FOR_APPROVAL, APPROVER, REJECT, tooLong);
        assertEquals(REJECTED, ApprovalPolicy.decide(READY_FOR_APPROVAL, UPLOADER, APPROVER, REJECT,
                "x".repeat(ApprovalPolicy.MAX_COMMENT_LENGTH)));
    }

    private static void assertRefused(Reason reason, String message, InvoiceStatus current, String actor,
                                      Decision decision, String comment) {
        ActionRefusedException e = assertThrows(ActionRefusedException.class,
                () -> ApprovalPolicy.decide(current, UPLOADER, actor, decision, comment));
        assertEquals(reason, e.reason());
        assertEquals(message, e.getMessage());
    }
}
