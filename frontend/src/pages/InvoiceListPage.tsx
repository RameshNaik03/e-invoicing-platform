import { useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { CHECKS, problemCount, summary } from '../checks';
import { CheckIcon, CrossIcon } from '../components/Icons';
import { Person } from '../components/Person';
import { day, money, text } from '../format';
import { links } from '../router';
import { isDecided } from '../rules';
import type { Invoice, InvoiceFormat } from '../types';

const FILTERS: { label: string; matches: (invoice: Invoice) => boolean }[] = [
  { label: 'All', matches: () => true },
  { label: 'Waiting', matches: (invoice) => !isDecided(invoice.status) },
  { label: 'Approved', matches: (invoice) => invoice.status === 'APPROVED' },
  { label: 'Rejected', matches: (invoice) => invoice.status === 'REJECTED' },
];

const FORMAT_LABELS: Record<InvoiceFormat, string> = {
  XRECHNUNG: 'XRechnung',
  ZUGFERD: 'ZUGFeRD',
  OTHER: 'Other',
  UNKNOWN: 'Unknown',
};

type View = 'all' | 'waiting' | 'problems';

export function InvoiceListPage({ view = 'all' }: { view?: View }) {
  const [invoices, setInvoices] = useState<Invoice[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [filter, setFilter] = useState(FILTERS[0]);

  useEffect(() => {
    api.invoices().then(setInvoices, (e) => setError(e instanceof ApiError ? e.message : 'Could not load the invoices.'));
  }, []);

  if (error) {
    return <p className="error" role="alert">{error}</p>;
  }
  if (!invoices) {
    return <p>Loading…</p>;
  }
  const matches = view === 'waiting'
    ? (invoice: Invoice) => !isDecided(invoice.status)
    : view === 'problems'
      ? (invoice: Invoice) => invoice.problemCount > 0
      : filter.matches;
  const shown = invoices.filter(matches);
  const title = view === 'waiting' ? 'Waiting for approval' : view === 'problems' ? 'Problems' : 'Invoices';

  return (
    <>
      <div className="page-head">
        <div>
          <h1>{title}</h1>
          <p className="sub">The newest 100 invoices from your company.</p>
        </div>
        {view === 'all' && (
          <div className="filters" role="group" aria-label="Show">
            {FILTERS.map((option) => (
              <button
                key={option.label}
                type="button"
                className={option === filter ? undefined : 'secondary'}
                aria-pressed={option === filter}
                onClick={() => setFilter(option)}
              >
                {option.label}
              </button>
            ))}
          </div>
        )}
      </div>
      {shown.length === 0 ? (
        <p>
          {invoices.length === 0
            ? 'No invoices yet.'
            : view === 'waiting'
              ? 'No invoices are waiting for approval.'
              : view === 'problems'
                ? 'No invoices with problems.'
                : filter === FILTERS[0]
                  ? 'No invoices yet.'
                  : 'No invoices with this status.'}
        </p>
      ) : (
        // The rows are laid out as a grid, which makes browsers forget that this is a table. The roles say it again.
        <table className="invoice-list" role="table">
          <thead role="rowgroup">
            <tr role="row">
              <th role="columnheader">Invoice</th>
              <th role="columnheader">The app checked</th>
              <th role="columnheader">A person decides</th>
            </tr>
          </thead>
          <tbody role="rowgroup">
            {shown.map((invoice) => (
              <InvoiceRow key={invoice.id} invoice={invoice} />
            ))}
          </tbody>
        </table>
      )}
    </>
  );
}

function InvoiceRow({ invoice }: { invoice: Invoice }) {
  const { findings } = invoice;
  return (
    <tr role="row">
      <td role="cell" className="cell-invoice">
        <div>
          <div className="seller">{text(invoice.sellerName)}</div>
          {/* The link covers the whole row, see styles.css. */}
          <a className="row-link" href={links.invoice(invoice.id)}>
            {invoice.number ?? '(no number)'}
          </a>{' '}
          <span className="hint" aria-hidden="true">·</span>{' '}
          <span className="hint">Format: {FORMAT_LABELS[invoice.invoiceFormat]}</span>
        </div>
        <div className="total">{money(invoice.grossTotal, invoice.currency)}</div>
      </td>
      <td role="cell" className="cell-app">
        {findings.length === 0 ? <CheckIcon /> : <CrossIcon />}
        <div>
          <div className="cell-title">
            {findings.length === 0 ? `All ${CHECKS.length} checks passed` : problemCount(invoice.problemCount)}
          </div>
          <div className="cell-text">{summary(findings)}</div>
        </div>
      </td>
      <td role="cell" className="cell-person">
        {isDecided(invoice.status) ? (
          <Person name={invoice.decidedBy} title={invoice.status === 'APPROVED' ? 'Approved' : 'Rejected'}>
            {invoice.decisionComment
              ? `${text(invoice.decidedBy)}: ${invoice.decisionComment}`
              : `${text(invoice.decidedBy)}, ${day(invoice.decidedAt)}`}
          </Person>
        ) : (
          <Person name={null} open title="Waiting">
            For an approver
          </Person>
        )}
      </td>
    </tr>
  );
}
