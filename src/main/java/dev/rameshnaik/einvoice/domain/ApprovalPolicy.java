package dev.rameshnaik.einvoice.domain;

import dev.rameshnaik.einvoice.domain.ActionRefusedException.Reason;

/**
 * The rules of the approval flow, in plain Java so they can be tested in milliseconds.
 * <ul>
 *   <li>A decision is final: APPROVED and REJECTED cannot change again.</li>
 *   <li>Four-eyes rule: nobody decides on an invoice they uploaded.</li>
 *   <li>Rejecting always needs a reason.</li>
 *   <li>An invoice with problems (NEEDS_REVIEW) can be approved only with a comment that explains why.</li>
 * </ul>
 */
public final class ApprovalPolicy {

    public static final int MAX_COMMENT_LENGTH = 1000;

    public enum Decision { APPROVE, REJECT }

    private ApprovalPolicy() {
    }

    /** Returns the new status, or throws ActionRefusedException with the reason the decision is not allowed. */
    public static InvoiceStatus decide(InvoiceStatus current, String uploadedBy, String actor, Decision decision,
                                       String comment) {
        if (current.isDecided()) {
            throw new ActionRefusedException(Reason.CONFLICT,
                    "This invoice was already decided (" + current + "). A decision cannot be changed.");
        }
        if (actor.equals(uploadedBy)) {
            throw new ActionRefusedException(Reason.FORBIDDEN,
                    "You uploaded this invoice, so another approver must decide on it.");
        }
        boolean hasComment = comment != null && !comment.isBlank();
        if (comment != null && hasComment && comment.length() > MAX_COMMENT_LENGTH) {
            throw new ActionRefusedException(Reason.INVALID_INPUT,
                    "The comment is too long (at most " + MAX_COMMENT_LENGTH + " characters).");
        }
        if (decision == Decision.REJECT && !hasComment) {
            throw new ActionRefusedException(Reason.INVALID_INPUT, "A reason is required to reject an invoice.");
        }
        if (decision == Decision.APPROVE && current == InvoiceStatus.NEEDS_REVIEW && !hasComment) {
            throw new ActionRefusedException(Reason.INVALID_INPUT,
                    "This invoice has problems. Write a comment that explains why you approve it anyway.");
        }
        return decision == Decision.APPROVE ? InvoiceStatus.APPROVED : InvoiceStatus.REJECTED;
    }
}
