import { summary, wrongAmount } from '../checks';
import { date, day, FORMAT_LABELS, money, text } from '../format';
import { links } from '../router';
import type { Invoice } from '../types';

/** One row per invoice. On a phone every row becomes a small block, see styles.css. The roles keep it a table there. */
export function InvoiceTable({ invoices, label, showDecision = false }: {
  invoices: Invoice[];
  label: string;
  /** Not needed where every invoice is still open. */
  showDecision?: boolean;
}) {
  return (
    <table className="stack invoice-table" role="table" aria-label={label}>
      <thead role="rowgroup">
        <tr role="row">
          <th role="columnheader">Invoice</th>
          <th role="columnheader">What the check found</th>
          {showDecision && <th role="columnheader">Decision</th>}
          <th role="columnheader">Due date</th>
          <th role="columnheader" className="amount">Total</th>
        </tr>
      </thead>
      <tbody role="rowgroup">
        {invoices.map((invoice) => (
          <InvoiceRow key={invoice.id} invoice={invoice} showDecision={showDecision} />
        ))}
      </tbody>
    </table>
  );
}

function InvoiceRow({ invoice, showDecision }: { invoice: Invoice; showDecision: boolean }) {
  const { findings, currency } = invoice;
  const wrong = wrongAmount(findings, currency);
  return (
    <tr role="row" className={invoice.problemCount > 0 ? 'has-problem' : undefined}>
      <td role="cell" data-label="Invoice">
        <div>
          <a className="row-link" href={links.invoice(invoice.id)}>
            <strong>{invoice.sellerName ?? '(no seller name)'}</strong>{' '}
            <span>{invoice.number ?? '(no number)'}</span>
          </a>
          {showDecision && <span className="hint">{FORMAT_LABELS[invoice.invoiceFormat]}</span>}
        </div>
      </td>
      <td role="cell" data-label="Check">
        <div>
          {summary(findings)}
          {wrong && <div>{wrong}</div>}
        </div>
      </td>
      {showDecision && <td role="cell" data-label="Decision"><Decision invoice={invoice} /></td>}
      <td role="cell" data-label="Due date">{date(invoice.dueDate)}</td>
      <td role="cell" data-label="Total" className="amount">{money(invoice.grossTotal, currency)}</td>
    </tr>
  );
}

function Decision({ invoice }: { invoice: Invoice }) {
  if (invoice.status !== 'APPROVED' && invoice.status !== 'REJECTED') {
    return <div>Open</div>;
  }
  return (
    <div>
      <StatusLabel status={invoice.status} />
      <div className="hint">{text(invoice.decidedBy)}, {day(invoice.decidedAt)}</div>
      {invoice.decisionComment && <div className="hint">{invoice.decisionComment}</div>}
    </div>
  );
}

export function StatusLabel({ status }: { status: 'APPROVED' | 'REJECTED' }) {
  return status === 'APPROVED' ? (
    <span className="status approved">Approved</span>
  ) : (
    <span className="status rejected">Rejected</span>
  );
}
