import type { Invoice, InvoiceStatus, Me } from './types';

// The approval rules from ApprovalPolicy.java, repeated here only to explain them before the user clicks.
// The server checks every rule again: these functions never allow anything the server would refuse.

export const MAX_COMMENT_LENGTH = 1000;

export type Decision = 'APPROVE' | 'REJECT';

export function isDecided(status: InvoiceStatus): boolean {
  return status === 'APPROVED' || status === 'REJECTED';
}

/** Why this user cannot decide on this invoice, or null if they can. */
export function whyNoDecision(me: Me, invoice: Invoice): string | null {
  if (!me.roles.includes('APPROVER')) {
    return 'Only approvers can approve or reject invoices.';
  }
  if (isDecided(invoice.status)) {
    return `This invoice was already ${invoice.status === 'APPROVED' ? 'approved' : 'rejected'}. A decision cannot be changed.`;
  }
  if (invoice.uploadedBy === me.username) {
    return 'You uploaded this invoice, so another approver must decide on it.';
  }
  return null;
}

/** What is wrong with the comment for this decision, or null if it is fine. */
export function commentProblem(decision: Decision, status: InvoiceStatus, comment: string): string | null {
  const text = comment.trim();
  if (text.length > MAX_COMMENT_LENGTH) {
    return `The comment is too long (at most ${MAX_COMMENT_LENGTH} characters).`;
  }
  if (decision === 'REJECT' && text === '') {
    return 'A reason is required to reject an invoice.';
  }
  if (decision === 'APPROVE' && status === 'NEEDS_REVIEW' && text === '') {
    return 'This invoice has problems. Write a comment that explains why you approve it anyway.';
  }
  return null;
}
