import { useState } from 'react';
import { api, ApiError } from '../api';
import { links, navigate } from '../router';
import type { SampleKind } from '../types';

const SAMPLES: { kind: SampleKind; label: string; description: string }[] = [
  { kind: 'CORRECT', label: 'Correct invoice', description: 'Everything adds up.' },
  { kind: 'WRONG_VAT', label: 'Wrong VAT', description: 'The VAT does not match the 19% rate.' },
  { kind: 'MISSING_FIELDS', label: 'Missing fields', description: 'The due date and the buyer reference are missing.' },
];

/** The demo's replacement for the upload: visitors create invented invoices instead of sending files. */
export function SampleButtons() {
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function create(kind: SampleKind) {
    setBusy(true);
    setError(null);
    try {
      const saved = await api.createSample(kind);
      navigate(links.invoice(saved.id));
    } catch (failure) {
      setError(failure instanceof ApiError ? failure.message : 'The sample could not be created. Try again.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <p>You cannot upload files in this demo. Each button creates a new invented invoice.</p>
      <ul className="samples">
        {SAMPLES.map(({ kind, label, description }) => (
          <li key={kind}>
            <button type="button" disabled={busy} onClick={() => create(kind)}>{label}</button>
            <span>{description}</span>
          </li>
        ))}
      </ul>
      {error && <p className="error" role="alert">{error}</p>}
    </>
  );
}
