import { useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { CHECKS, problemCount, summary } from '../checks';
import { CheckIcon, CrossIcon } from '../components/Icons';
import { Person } from '../components/Person';
import { day, money, text } from '../format';
import { links } from '../router';
import { isDecided } from '../rules';
import type { Invoice } from '../types';

const FILTERS: { label: string; matches: (invoice: Invoice) => boolean }[] = [
  { label: 'All', matches: () => true },
  { label: 'Waiting', matches: (invoice) => !isDecided(invoice.status) },
  { label: 'Approved', matches: (invoice) => invoice.status === 'APPROVED' },
  { label: 'Rejected', matches: (invoice) => invoice.status === 'REJECTED' },
];

export function InvoiceListPage() {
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
  const shown = invoices.filter(filter.matches);
  const waiting = invoices.filter((invoice) => !isDecided(invoice.status)).length;

  return (
    <>
      <div className="page-head">
        <div>
          <h1>Invoices</h1>
          <p className="sub">
            {waiting === 0 ? 'None are' : waiting === 1 ? '1 is' : `${waiting} are`} waiting for a decision
          </p>
        </div>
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
      </div>
      {shown.length === 0 ? (
        <p>No invoices{filter === FILTERS[0] ? ' yet' : ' with this status'}.</p>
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
      <p className="hint">The newest 100 invoices.</p>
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
          </a>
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
