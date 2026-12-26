import { type FormEvent, useState } from 'react';
import { api, ApiError } from '../api';
import { ChecksPreview } from '../components/ChecksPanel';
import { links, navigate } from '../router';

export function UploadPage({ aiEnabled }: { aiEnabled: boolean }) {
  const [file, setFile] = useState<File | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [plainPdf, setPlainPdf] = useState(false);
  const [busy, setBusy] = useState<'upload' | 'ai' | null>(null);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (!file) {
      setError('Choose a file first.');
      return;
    }
    setBusy('upload');
    setError(null);
    setPlainPdf(false);
    try {
      const saved = await api.upload(file);
      navigate(links.invoice(saved.id));
    } catch (failure) {
      setError(failure instanceof ApiError ? failure.message : 'The upload failed. Try again.');
      setPlainPdf(failure instanceof ApiError && failure.code === 'PDF_WITHOUT_INVOICE_DATA');
    } finally {
      setBusy(null);
    }
  }

  /** Only on this explicit click does the PDF leave the server. */
  async function readWithAi() {
    if (!file) {
      return;
    }
    setBusy('ai');
    setError(null);
    try {
      const draft = await api.createDraft(file);
      navigate(links.draft(draft.id));
    } catch (failure) {
      setError(failure instanceof ApiError ? failure.message : 'The PDF could not be read. Try again.');
    } finally {
      setBusy(null);
    }
  }

  return (
    <>
      <h1>Upload an invoice</h1>
      <div className="halves">
        <form onSubmit={submit} className="half person-half">
          <h2>You choose a file</h2>
          <p className="sub">
            XRechnung as UBL or CII XML, or a ZUGFeRD / Factur-X PDF. At most 5 MB. The app decides the format from the
            content, not from the file name.
            {aiEnabled && ' A PDF without invoice data inside can be read with AI.'}
          </p>
          <label htmlFor="file">File</label>
          <input
            id="file"
            type="file"
            accept=".xml,.pdf,application/xml,text/xml,application/pdf"
            onChange={(e) => {
              setFile(e.target.files?.[0] ?? null);
              setPlainPdf(false);
              setError(null);
            }}
          />
          {error && (
            <p className="error" role="alert">
              {error}
            </p>
          )}
          <button type="submit" disabled={busy !== null}>
            {busy === 'upload' ? 'Uploading…' : 'Upload'}
          </button>
        </form>
        <ChecksPreview>Right after the upload, before anyone decides.</ChecksPreview>
      </div>

      {plainPdf && aiEnabled && (
        <section className="panel" aria-label="Read with AI">
          <h2>Read this PDF with AI?</h2>
          <p>
            This PDF is only a printed page, without the data a computer can read. The AI can read the values for you.
            You then check every value against the PDF before anything is saved.
          </p>
          <p className="hint">This sends the PDF to Anthropic's Claude API. It usually takes less than a minute.</p>
          <button type="button" disabled={busy !== null} onClick={readWithAi}>
            {busy === 'ai' ? 'Reading… (this can take a minute)' : 'Read with AI'}
          </button>
        </section>
      )}
    </>
  );
}
