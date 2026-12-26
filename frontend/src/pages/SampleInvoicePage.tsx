import { useState } from 'react';
import { api, ApiError } from '../api';
import { links, navigate } from '../router';
import type { SampleKind } from '../types';

const SAMPLES: { kind: SampleKind; label: string; description: string }[] = [
  { kind: 'CORRECT', label: 'Correct invoice', description: 'Everything adds up. It is ready for approval.' },
  { kind: 'WRONG_VAT', label: 'Wrong VAT', description: 'The VAT amount does not match the 19% rate.' },
  { kind: 'MISSING_FIELDS', label: 'Missing fields', description: 'The due date and the buyer reference are missing.' },
];

/** The demo's replacement for the upload page: visitors create invented invoices instead of sending files. */
export function SampleInvoicePage() {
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
      <h1>Create a sample invoice</h1>
      <section className="panel" aria-label="Sample invoices">
        <p className="hint">
          Files cannot be uploaded in this demo. Each button creates a new invented invoice, which is read, checked and
          saved like an uploaded file.
        </p>
        <ul className="demo-users">
          {SAMPLES.map(({ kind, label, description }) => (
            <li key={kind}>
              <button type="button" disabled={busy} onClick={() => create(kind)}>
                {label}
              </button>{' '}
              {description}
            </li>
          ))}
        </ul>
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
      </section>
    </>
  );
}
