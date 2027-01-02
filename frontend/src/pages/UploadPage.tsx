import { UploadForm } from '../components/UploadForm';

export function UploadPage({ aiEnabled }: { aiEnabled: boolean }) {
  return (
    <>
      <h1>Add an invoice</h1>
      <p>
        The app checks required fields, line amounts, VAT, totals, dates and duplicates right after the upload. Then an
        approver decides.
      </p>
      <section className="panel narrow" aria-label="Upload">
        <UploadForm aiEnabled={aiEnabled} />
      </section>
    </>
  );
}
