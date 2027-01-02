import { SampleButtons } from '../components/SampleButtons';

export function SampleInvoicePage() {
  return (
    <>
      <h1>Create a sample invoice</h1>
      <section className="panel narrow" aria-label="Sample invoices">
        <SampleButtons />
      </section>
    </>
  );
}
