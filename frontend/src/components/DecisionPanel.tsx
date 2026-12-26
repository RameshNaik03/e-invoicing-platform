import { useState } from 'react';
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
  // Demo only: which decision the list of reasons belongs to. It starts with the likely one.
  const [chosen, setChosen] = useState<Decision>(needsComment ? 'REJECT' : 'APPROVE');
  const [switched, setSwitched] = useState(false);
  const [comment, setComment] = useState('');
  const [problem, setProblem] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  if (isDecided(invoice.status)) {
    const decision = invoice.status === 'APPROVED' ? 'Approved' : 'Rejected';
    return <p className="decision-note">{decision}. This decision is final.</p>;
  }
  const blocked = whyNoDecision(me, invoice);
  if (blocked) {
    // Only approvers see why they cannot decide; for everyone else the panel is simply not there.
    return me.roles.includes('APPROVER') ? <p className="decision-note">{blocked}</p> : null;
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

  /** Demo only: the first click on the other button shows its reasons, the second one sends the decision. */
  function chooseOrDecide(decision: Decision) {
    if (decision === chosen) {
      void decide(decision);
      return;
    }
    setChosen(decision);
    setComment(''); // A reason for one decision never fits the other.
    setProblem(null);
    setSwitched(true);
  }

  const labels: Record<Decision, string> = {
    REJECT: 'Reject invoice',
    APPROVE: needsComment ? 'Approve anyway' : 'Approve invoice',
  };
  const order: Decision[] = needsComment ? ['REJECT', 'APPROVE'] : ['APPROVE', 'REJECT'];
  const error = problem && (
    <p className="error" role="alert">
      {problem}
    </p>
  );

  if (demo) {
    const reasons = (chosen === 'APPROVE' ? demo.approveComments : demo.rejectReasons) ?? [];
    const optional = chosen === 'APPROVE' && !needsComment;
    return (
      <div className="decision">
        <label htmlFor="decision-comment">Your reason</label>
        <select id="decision-comment" value={comment} onChange={(event) => setComment(event.target.value)}>
          <option value="">{optional ? 'No reason (optional)' : `Choose a reason to ${chosen.toLowerCase()}`}</option>
          {reasons.map((text) => (
            <option key={text}>{text}</option>
          ))}
        </select>
        <p className="hint" role="status">
          {switched && `The list now shows the reasons to ${chosen.toLowerCase()}. Click “${labels[chosen]}” to finish.`}
        </p>
        {error}
        <div className="actions">
          {order.map((decision) => (
            <button
              key={decision}
              type="button"
              className={decision === chosen ? undefined : 'secondary'}
              disabled={busy}
              onClick={() => chooseOrDecide(decision)}
            >
              {labels[decision]}
            </button>
          ))}
        </div>
      </div>
    );
  }

  return (
    <div className="decision">
      <label htmlFor="decision-comment">Your reason</label>
      <p className="hint" id="decision-hint">
        {needsComment
          ? 'This invoice has problems. To approve it anyway, explain why. Rejecting always needs a reason.'
          : 'Optional when approving. Rejecting needs a reason.'}
      </p>
      <textarea
        id="decision-comment"
        aria-describedby="decision-hint"
        value={comment}
        maxLength={MAX_COMMENT_LENGTH}
        rows={3}
        onChange={(event) => setComment(event.target.value)}
      />
      {error}
      <div className="actions">
        {order.map((decision, index) => (
          <button
            key={decision}
            type="button"
            className={index === 0 ? undefined : 'secondary'}
            disabled={busy}
            onClick={() => decide(decision)}
          >
            {labels[decision]}
          </button>
        ))}
      </div>
    </div>
  );
}
