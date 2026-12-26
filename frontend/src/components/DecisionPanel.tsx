import { useState } from 'react';
import { api, ApiError } from '../api';
import { commentProblem, type Decision, MAX_COMMENT_LENGTH, whyNoDecision } from '../rules';
import type { DemoInfo, Invoice, Me } from '../types';

interface Props {
  me: Me;
  invoice: Invoice;
  onDecided: (invoice: Invoice) => void;
  /** On a demo server, a fixed list replaces the free text. */
  demo?: DemoInfo | null;
}

/** Approve or reject. Explains the rules up front; the server still checks every one of them. */
export function DecisionPanel({ me, invoice, onDecided, demo = null }: Props) {
  const [comment, setComment] = useState('');
  const [problem, setProblem] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const blocked = whyNoDecision(me, invoice);
  if (blocked) {
    // Only approvers see why they cannot decide; for everyone else the panel is simply not there.
    return me.roles.includes('APPROVER') ? (
      <section className="panel" aria-label="Decision">
        <p className="note">{blocked}</p>
      </section>
    ) : null;
  }

  async function decide(decision: Decision) {
    const local = commentProblem(decision, invoice.status, comment);
    if (local) {
      setProblem(local);
      return;
    }
    setBusy(true);
    setProblem(null);
    try {
      const text = comment.trim();
      const updated = decision === 'APPROVE' ? await api.approve(invoice.id, text) : await api.reject(invoice.id, text);
      setComment('');
      onDecided(updated);
    } catch (error) {
      setProblem(error instanceof ApiError ? error.message : 'The decision could not be saved. Try again.');
    } finally {
      setBusy(false);
    }
  }

  const needsComment = invoice.status === 'NEEDS_REVIEW';
  return (
    <section className="panel" aria-label="Decision">
      <h2>Decision</h2>
      <p className="hint">
        {needsComment
          ? 'This invoice has problems. To approve it anyway, explain why. Rejecting always needs a reason.'
          : 'A comment is optional when approving. Rejecting needs a reason.'}
      </p>
      <label htmlFor="decision-comment">Comment or reason</label>
      {demo ? (
        <select id="decision-comment" value={comment} onChange={(event) => setComment(event.target.value)}>
          <option value="">No comment</option>
          <optgroup label="To approve">
            {demo.approveComments?.map((text) => (
              <option key={text}>{text}</option>
            ))}
          </optgroup>
          <optgroup label="To reject">
            {demo.rejectReasons?.map((text) => (
              <option key={text}>{text}</option>
            ))}
          </optgroup>
        </select>
      ) : (
        <textarea
          id="decision-comment"
          value={comment}
          maxLength={MAX_COMMENT_LENGTH}
          rows={3}
          onChange={(event) => setComment(event.target.value)}
        />
      )}
      {problem && (
        <p className="error" role="alert">
          {problem}
        </p>
      )}
      <div className="actions">
        <button type="button" className="approve" disabled={busy} onClick={() => decide('APPROVE')}>
          Approve
        </button>
        <button type="button" className="reject" disabled={busy} onClick={() => decide('REJECT')}>
          Reject
        </button>
      </div>
    </section>
  );
}
