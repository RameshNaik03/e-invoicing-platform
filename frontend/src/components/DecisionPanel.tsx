import { type FormEvent, useState } from 'react';
import { api, ApiError } from '../api';
import { commentProblem, type Decision, isDecided, MAX_COMMENT_LENGTH, whyNoDecision } from '../rules';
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
  const needsComment = invoice.status === 'NEEDS_REVIEW';
  // Nothing is chosen at the start: the app does not suggest a decision.
  const [chosen, setChosen] = useState<Decision | null>(null);
  const [comment, setComment] = useState('');
  const [problem, setProblem] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  if (isDecided(invoice.status)) {
    const approved = invoice.status === 'APPROVED';
    return (
      <p className={approved ? 'decided approved' : 'decided rejected'}>
        {approved ? 'Approved' : 'Rejected'}. This decision is final.
      </p>
    );
  }
  const blocked = whyNoDecision(me, invoice);
  if (blocked) {
    // Only approvers see why they cannot decide; for everyone else the panel is simply not there.
    return me.roles.includes('APPROVER') ? <p>{blocked}</p> : null;
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (chosen === null) {
      setProblem('Choose reject or approve first.');
      return;
    }
    const local = commentProblem(chosen, invoice.status, comment);
    if (local) {
      setProblem(local);
      return;
    }
    setBusy(true);
    setProblem(null);
    try {
      const text = comment.trim();
      const updated = chosen === 'APPROVE' ? await api.approve(invoice.id, text) : await api.reject(invoice.id, text);
      setComment('');
      onDecided(updated);
    } catch (error) {
      setProblem(error instanceof ApiError ? error.message : 'The decision could not be saved. Try again.');
    } finally {
      setBusy(false);
    }
  }

  function choose(decision: Decision) {
    setChosen(decision);
    setProblem(null);
    if (demo) {
      setComment(''); // The fixed reasons for one decision never fit the other.
    }
  }

  const button =
    chosen === null ? 'Save decision' : chosen === 'REJECT' ? 'Reject invoice' : needsComment ? 'Approve anyway' : 'Approve invoice';
  const optional = chosen === 'APPROVE' && !needsComment;
  const hint =
    chosen === null
      ? 'Choose reject or approve first.'
      : chosen === 'REJECT'
        ? 'Rejecting needs a reason.'
        : needsComment
          ? 'This invoice has problems. Say why you approve it anyway.'
          : 'You can leave this empty.';

  return (
    <form className="decision" onSubmit={submit} aria-label="Decision">
      <fieldset disabled={busy}>
        <legend className="sr-only">Reject or approve</legend>
        {(['REJECT', 'APPROVE'] as const).map((decision) => (
          <label key={decision} className="choice">
            <input type="radio" name="decision" checked={chosen === decision} onChange={() => choose(decision)} />
            {decision === 'REJECT' ? 'Reject' : 'Approve'}
          </label>
        ))}
      </fieldset>
      <label htmlFor="decision-comment">Your reason</label>
      <p className="hint" id="decision-hint">{hint}</p>
      {demo ? (
        <select
          id="decision-comment"
          aria-describedby="decision-hint"
          value={comment}
          disabled={chosen === null || busy}
          onChange={(event) => setComment(event.target.value)}
        >
          <option value="">{optional ? 'No reason' : 'Choose a reason'}</option>
          {((chosen === 'APPROVE' ? demo.approveComments : chosen === 'REJECT' ? demo.rejectReasons : []) ?? []).map((text) => (
            <option key={text}>{text}</option>
          ))}
        </select>
      ) : (
        <textarea
          id="decision-comment"
          aria-describedby="decision-hint"
          value={comment}
          maxLength={MAX_COMMENT_LENGTH}
          rows={3}
          onChange={(event) => setComment(event.target.value)}
        />
      )}
      {problem && <p className="error" role="alert">{problem}</p>}
      <button type="submit" disabled={busy}>{button}</button>
    </form>
  );
}
