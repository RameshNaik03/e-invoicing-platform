import { type DragEvent, type FormEvent, useState } from 'react';
import { api, ApiError } from '../api';
import { links, navigate } from '../router';

/** Choose a file or drop it, then upload it. Used on the overview and on the page "Add an invoice". */
export function UploadForm({ aiEnabled }: { aiEnabled: boolean }) {
  const [file, setFile] = useState<File | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [plainPdf, setPlainPdf] = useState(false);
  const [dragging, setDragging] = useState(false);
  const [busy, setBusy] = useState<'upload' | 'ai' | null>(null);

  function choose(chosen: File | null) {
    setFile(chosen);
    setPlainPdf(false);
    setError(null);
  }

  function drop(event: DragEvent) {
    event.preventDefault(); // Otherwise the browser would open the file.
    setDragging(false);
    if (busy !== null) {
      return;
    }
    if (event.dataTransfer.files.length !== 1) {
      setError('Drop one file at a time.');
      return;
    }
    choose(event.dataTransfer.files[0]);
  }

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
      <form onSubmit={submit} className="upload-form">
        <div
          className={dragging ? 'drop dragging' : 'drop'}
          data-testid="drop-area"
          onDragOver={(event) => {
            event.preventDefault();
            setDragging(true);
          }}
          onDragLeave={() => setDragging(false)}
          onDrop={drop}
        >
          <p>Drop a file here or choose one.</p>
          <input
            id="file"
            className="sr-only"
            type="file"
            accept=".xml,.pdf,application/xml,text/xml,application/pdf"
            aria-label="File"
            onChange={(event) => {
              choose(event.target.files?.[0] ?? null);
              event.target.value = ''; // So choosing the same file again is noticed.
            }}
          />
          <label htmlFor="file" className="file-button">Choose a file</label>
          <p className="file-name" aria-live="polite">{file ? file.name : 'No file chosen.'}</p>
        </div>
        <p className="hint">
          XRechnung (XML) or ZUGFeRD (PDF), at most 5 MB.
          {aiEnabled && ' A PDF without invoice data inside can be read with AI.'}
        </p>
        {error && <p className="error" role="alert">{error}</p>}
        <button type="submit" disabled={busy !== null}>{busy === 'upload' ? 'Uploading…' : 'Upload'}</button>
      </form>

      {plainPdf && aiEnabled && (
        <section className="panel" aria-label="Read with AI">
          <h3>Read this PDF with AI?</h3>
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
