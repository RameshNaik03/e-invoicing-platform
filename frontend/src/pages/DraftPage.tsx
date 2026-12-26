import { useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { dateTime } from '../format';
import { links, navigate } from '../router';
import type { DataLine, DataTotals, DataVat, Draft, InvoiceData, Me } from '../types';

const EMPTY_LINE: DataLine = { id: '', itemName: '', quantity: '', unitPrice: '', netAmount: '' };
const EMPTY_VAT: DataVat = { category: 'S', rate: '', taxableAmount: '', taxAmount: '' };

const LINE_LABELS: Record<keyof DataLine, string> = {
  id: 'No.',
  itemName: 'Item',
  quantity: 'Quantity',
  unitPrice: 'Unit price',
  netAmount: 'Amount',
};
const VAT_LABELS: Record<keyof DataVat, string> = {
  category: 'Category',
  rate: 'Rate %',
  taxableAmount: 'Taxable amount',
  taxAmount: 'VAT amount',
};

const HEADER_FIELDS: { key: keyof InvoiceData; label: string; hint?: string }[] = [
  { key: 'number', label: 'Invoice number' },
  { key: 'issueDate', label: 'Issue date', hint: 'YYYY-MM-DD' },
  { key: 'dueDate', label: 'Due date', hint: 'YYYY-MM-DD' },
  { key: 'paymentTerms', label: 'Payment terms' },
  { key: 'currency', label: 'Currency', hint: 'for example EUR' },
  { key: 'buyerReference', label: 'Buyer reference' },
  { key: 'sellerName', label: 'Seller' },
  { key: 'sellerTaxId', label: 'Seller VAT ID' },
  { key: 'buyerName', label: 'Buyer' },
];

const TOTAL_FIELDS: { key: keyof DataTotals; label: string }[] = [
  { key: 'lineTotal', label: 'Sum of lines' },
  { key: 'allowances', label: 'Discounts' },
  { key: 'charges', label: 'Charges' },
  { key: 'net', label: 'Total without VAT' },
  { key: 'vat', label: 'VAT total' },
  { key: 'gross', label: 'Total with VAT' },
  { key: 'prepaid', label: 'Already paid' },
  { key: 'amountDue', label: 'Amount due' },
];

/**
 * The person's check of what the AI read. Every value can be changed. Nothing is an invoice until "Confirm";
 * then the server runs the normal rules on exactly these values.
 */
export function DraftPage({ me, id }: { me: Me; id: string }) {
  const [draft, setDraft] = useState<Draft | null>(null);
  const [data, setData] = useState<InvoiceData | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    api.draft(id).then(
      (loaded) => {
        setDraft(loaded);
        setData(withLists(loaded.extracted));
      },
      (e) => setLoadError(e instanceof ApiError ? e.message : 'Could not load the draft.'),
    );
  }, [id]);

  if (loadError) {
    return <p className="error" role="alert">{loadError}</p>;
  }
  if (!draft || !data) {
    return <p>Loading…</p>;
  }

  const mine = draft.createdBy === me.username;
  const editable = draft.status === 'OPEN' && mine;

  function set<K extends keyof InvoiceData>(key: K, value: InvoiceData[K]) {
    setData((current) => (current ? { ...current, [key]: value } : current));
  }

  function setLine(index: number, key: keyof DataLine, value: string) {
    set('lines', data!.lines.map((line, i) => (i === index ? { ...line, [key]: value } : line)));
  }

  function setVat(index: number, key: keyof DataVat, value: string) {
    set('vatBreakdown', data!.vatBreakdown.map((vat, i) => (i === index ? { ...vat, [key]: value } : vat)));
  }

  async function confirm() {
    setBusy(true);
    setError(null);
    try {
      const saved = await api.confirmDraft(id, data!);
      navigate(links.invoice(saved.id));
    } catch (failure) {
      setError(failure instanceof ApiError ? failure.message : 'The invoice could not be saved. Try again.');
    } finally {
      setBusy(false);
    }
  }

  async function discard() {
    if (!window.confirm('Discard this draft? The PDF will not become an invoice.')) {
      return;
    }
    setBusy(true);
    try {
      await api.discardDraft(id);
      navigate(links.upload);
    } catch (failure) {
      setError(failure instanceof ApiError ? failure.message : 'The draft could not be discarded.');
      setBusy(false);
    }
  }

  return (
    <>
      <h1>Check what the AI read</h1>
      <p className="sub">These values were read by AI and can be wrong.</p>

      {draft.status === 'CONFIRMED' && (
        <p className="note">
          This draft was confirmed. {draft.invoiceId && <a href={links.invoice(draft.invoiceId)}>Open the invoice</a>}
        </p>
      )}
      {draft.status === 'DISCARDED' && <p className="note">This draft was discarded.</p>}
      {draft.status === 'OPEN' && !mine && (
        <p className="note">Only {draft.createdBy}, who had this PDF read, can confirm or discard it.</p>
      )}
      {editable && (
        <p className="hint">
          Compare every value with the PDF and correct what is wrong. Write amounts like 1190.00 and dates like
          2026-12-31. After you confirm, the normal checks run and an approver decides as usual.
        </p>
      )}

      <div className="draft">
        <div className="draft-pdf">
          <iframe title="The PDF that was read" src={api.draftFileUrl(id)} />
          <a href={api.draftFileUrl(id)} target="_blank" rel="noopener noreferrer">
            Open the PDF in a new tab
          </a>
        </div>

        <form className="panel draft-form" onSubmit={(event) => event.preventDefault()}>
          {data.notes && (
            <div className="note" role="note">
              <strong>Notes from the AI:</strong> {data.notes}
            </div>
          )}
          <fieldset disabled={!editable || busy}>
            <legend>Invoice</legend>
            <div className="field-grid">
              {HEADER_FIELDS.map((field) => (
                <label key={field.key}>
                  {field.label}
                  {field.hint && <span className="hint"> ({field.hint})</span>}
                  <input
                    value={data[field.key] as string}
                    onChange={(e) => set(field.key, e.target.value as never)}
                  />
                </label>
              ))}
            </div>

            <h2 className="part">Lines</h2>
            <table className="stack edit-table" role="table">
              <thead role="rowgroup">
                <tr role="row">
                  <th role="columnheader">No.</th>
                  <th role="columnheader">Item</th>
                  <th role="columnheader">Quantity</th>
                  <th role="columnheader">Unit price</th>
                  <th role="columnheader">Amount</th>
                  <th role="columnheader">
                    <span className="sr-only">Action</span>
                  </th>
                </tr>
              </thead>
              <tbody role="rowgroup">
                {data.lines.map((line, index) => (
                  <tr role="row" key={index}>
                    {(['id', 'itemName', 'quantity', 'unitPrice', 'netAmount'] as const).map((key) => (
                      <td key={key} role="cell" data-label={LINE_LABELS[key]}>
                        <input
                          aria-label={`Line ${index + 1} ${key}`}
                          value={line[key]}
                          onChange={(e) => setLine(index, key, e.target.value)}
                        />
                      </td>
                    ))}
                    <td role="cell">
                      <button
                        type="button"
                        className="small"
                        onClick={() => set('lines', data.lines.filter((_, i) => i !== index))}
                      >
                        Remove
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            <button type="button" className="small add" onClick={() => set('lines', [...data.lines, { ...EMPTY_LINE }])}>
              Add line
            </button>

            <h2 className="part">VAT</h2>
            <table className="stack edit-table" role="table">
              <thead role="rowgroup">
                <tr role="row">
                  <th role="columnheader">Category</th>
                  <th role="columnheader">Rate %</th>
                  <th role="columnheader">Taxable amount</th>
                  <th role="columnheader">VAT amount</th>
                  <th role="columnheader">
                    <span className="sr-only">Action</span>
                  </th>
                </tr>
              </thead>
              <tbody role="rowgroup">
                {data.vatBreakdown.map((vat, index) => (
                  <tr role="row" key={index}>
                    {(['category', 'rate', 'taxableAmount', 'taxAmount'] as const).map((key) => (
                      <td key={key} role="cell" data-label={VAT_LABELS[key]}>
                        <input
                          aria-label={`VAT row ${index + 1} ${key}`}
                          value={vat[key]}
                          onChange={(e) => setVat(index, key, e.target.value)}
                        />
                      </td>
                    ))}
                    <td role="cell">
                      <button
                        type="button"
                        className="small"
                        onClick={() => set('vatBreakdown', data.vatBreakdown.filter((_, i) => i !== index))}
                      >
                        Remove
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            <button
              type="button"
              className="small add"
              onClick={() => set('vatBreakdown', [...data.vatBreakdown, { ...EMPTY_VAT }])}
            >
              Add VAT rate
            </button>

            <h2 className="part">Totals</h2>
            <div className="field-grid">
              {TOTAL_FIELDS.map((field) => (
                <label key={field.key}>
                  {field.label}
                  <input
                    value={data.totals[field.key]}
                    onChange={(e) => set('totals', { ...data.totals, [field.key]: e.target.value })}
                  />
                </label>
              ))}
            </div>
          </fieldset>

          {error && (
            <p className="error" role="alert">
              {error}
            </p>
          )}
          {editable && (
            <div className="draft-decision person-half">
              <h2>You decide</h2>
              <p className="sub">Nothing becomes an invoice before you confirm it.</p>
              <div className="actions">
                <button type="button" disabled={busy} onClick={confirm}>
                  Confirm and check
                </button>
                <button type="button" className="secondary" disabled={busy} onClick={discard}>
                  Discard
                </button>
              </div>
            </div>
          )}
          <p className="hint">
            Read by {draft.model} for {draft.createdBy}, {dateTime(draft.createdAt)}.
          </p>
        </form>
      </div>
    </>
  );
}

/** The AI may leave lists out; the form always needs them, and every value as text. */
function withLists(data: InvoiceData): InvoiceData {
  const text = (value: unknown) => (typeof value === 'string' ? value : '');
  const totals = data.totals ?? ({} as DataTotals);
  return {
    ...data,
    ...Object.fromEntries(HEADER_FIELDS.map((f) => [f.key, text(data[f.key])])),
    lines: (data.lines ?? []).map((line) => ({
      id: text(line.id),
      itemName: text(line.itemName),
      quantity: text(line.quantity),
      unitPrice: text(line.unitPrice),
      netAmount: text(line.netAmount),
    })),
    vatBreakdown: (data.vatBreakdown ?? []).map((vat) => ({
      category: text(vat.category),
      rate: text(vat.rate),
      taxableAmount: text(vat.taxableAmount),
      taxAmount: text(vat.taxAmount),
    })),
    totals: Object.fromEntries(TOTAL_FIELDS.map((f) => [f.key, text(totals[f.key])])) as unknown as DataTotals,
    notes: text(data.notes),
  };
}
