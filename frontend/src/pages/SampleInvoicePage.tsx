import { useState } from 'react';
import { api, ApiError } from '../api';
import { ChecksPreview } from '../components/ChecksPanel';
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
      <div className="halves">
        <section className="half person-half" aria-label="Sample invoices">
          <h2>You choose</h2>
          <p className="sub">Files cannot be uploaded in this demo. Each button creates a new invented invoice.</p>
          <ul className="samples">
            {SAMPLES.map(({ kind, label, description }) => (
              <li key={kind}>
                <button type="button" disabled={busy} onClick={() => create(kind)}>
                  {label}
                </button>
                <span>{description}</span>
              </li>
            ))}
          </ul>
          {error && (
            <p className="error" role="alert">
              {error}
            </p>
          )}
        </section>
        <ChecksPreview>Each sample is read, checked and saved like a real file.</ChecksPreview>
      </div>
    </>
  );
}
