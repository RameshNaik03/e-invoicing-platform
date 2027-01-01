import { describe, expect, it } from 'vitest';
import { commentProblem, whyNoDecision } from './rules';
import { approver, invoice, uploader } from './testData';

describe('whyNoDecision', () => {
  it('lets another approver decide on an open invoice', () => {
    expect(whyNoDecision(approver, invoice())).toBeNull();
    expect(whyNoDecision(approver, invoice({ status: 'NEEDS_REVIEW' }))).toBeNull();
  });

  it('explains the four-eyes rule on your own upload', () => {
    const both = { username: 'anna', roles: ['UPLOADER', 'APPROVER'] as const, companyName: 'Example Company' };
    expect(whyNoDecision({ ...both, roles: [...both.roles] }, invoice())).toBe(
      'You uploaded this invoice, so another approver must decide on it.',
    );
  });

  it('says a decision is final', () => {
    expect(whyNoDecision(approver, invoice({ status: 'APPROVED' }))).toBe(
      'This invoice was already approved. A decision cannot be changed.',
    );
    expect(whyNoDecision(approver, invoice({ status: 'REJECTED' }))).toBe(
      'This invoice was already rejected. A decision cannot be changed.',
    );
  });

  it('needs the approver role', () => {
    expect(whyNoDecision(uploader, invoice({ uploadedBy: 'someone-else' }))).toBe(
      'Only approvers can approve or reject invoices.',
    );
  });

  it('allows invoices from before logins existed, which have no uploader', () => {
    expect(whyNoDecision(approver, invoice({ uploadedBy: null }))).toBeNull();
  });
});

describe('commentProblem', () => {
  it('needs a reason to reject', () => {
    expect(commentProblem('REJECT', 'READY_FOR_APPROVAL', '   ')).toBe('A reason is required to reject an invoice.');
    expect(commentProblem('REJECT', 'READY_FOR_APPROVAL', 'Wrong buyer')).toBeNull();
  });

  it('needs a comment to approve an invoice with problems, but not a clean one', () => {
    expect(commentProblem('APPROVE', 'NEEDS_REVIEW', '')).toBe(
      'This invoice has problems. Write a comment that explains why you approve it anyway.',
    );
    expect(commentProblem('APPROVE', 'NEEDS_REVIEW', 'Seller confirmed by phone')).toBeNull();
    expect(commentProblem('APPROVE', 'READY_FOR_APPROVAL', '')).toBeNull();
  });

  it('limits the length like the server', () => {
    expect(commentProblem('REJECT', 'READY_FOR_APPROVAL', 'x'.repeat(1001))).toBe(
      'The comment is too long (at most 1000 characters).',
    );
    expect(commentProblem('REJECT', 'READY_FOR_APPROVAL', 'x'.repeat(1000))).toBeNull();
  });
});
