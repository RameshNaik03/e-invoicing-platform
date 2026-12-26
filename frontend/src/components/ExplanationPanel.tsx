import { useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { dateTime } from '../format';
import type { Explanation } from '../types';

/**
 * The AI's explanation of the findings. Clearly marked, and only advice: it changes no status and no decision.
 * Shown when an explanation exists, or when AI help is on and the invoice has findings.
 */
export function ExplanationPanel({ invoiceId, aiEnabled }: { invoiceId: string; aiEnabled: boolean }) {
  const [explanation, setExplanation] = useState<Explanation | null | undefined>(undefined);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    api.explanation(invoiceId).then(setExplanation, () => setExplanation(null));
  }, [invoiceId]);

  if (explanation === undefined || (explanation === null && !aiEnabled)) {
    return null;
  }

  async function explain() {
    setBusy(true);
    setError(null);
    try {
      setExplanation(await api.explain(invoiceId));
    } catch (failure) {
      setError(failure instanceof ApiError ? failure.message : 'The explanation could not be loaded. Try again.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="ai-box" aria-label="AI explanation">
      <h3>AI explanation (can be wrong)</h3>
      {explanation ? (
        <>
          <p>{explanation.whatIsWrong}</p>
          <p>{explanation.likelyCause}</p>
          <p>{explanation.whatToDo}</p>
          <p className="hint">
            Written by AI. Asked by {explanation.createdBy}, {dateTime(explanation.createdAt)}, {explanation.model}. The
            problems above come from the fixed rules and are what counts.
          </p>
        </>
      ) : (
        <>
          <p className="hint">
            The AI can explain these problems in plain words. It gets the values and findings shown on this page, not
            the file, and they are sent to Anthropic's Claude API.
          </p>
          {error && (
            <p className="error" role="alert">
              {error}
            </p>
          )}
          <button type="button" disabled={busy} onClick={explain}>
            {busy ? 'Asking…' : 'Explain with AI'}
          </button>
        </>
      )}
    </section>
  );
}
