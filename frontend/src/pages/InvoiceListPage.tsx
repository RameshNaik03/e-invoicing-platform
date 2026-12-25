import { useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { StatusBadge } from '../components/StatusBadge';
import { dateTime, money, STATUS_LABELS, text } from '../format';
import { links } from '../router';
import { ALL_STATUSES, type Invoice, type InvoiceStatus } from '../types';

export function InvoiceListPage() {
  const [invoices, setInvoices] = useState<Invoice[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [filter, setFilter] = useState<InvoiceStatus | 'ALL'>('ALL');

  useEffect(() => {
    api.invoices().then(setInvoices, (e) => setError(e instanceof ApiError ? e.message : 'Could not load the invoices.'));
  }, []);

  if (error) {
    return <p className="error" role="alert">{error}</p>;
  }
  if (!invoices) {
    return <p>Loading…</p>;
  }
  const shown = filter === 'ALL' ? invoices : invoices.filter((invoice) => invoice.status === filter);

  return (
    <>
      <div className="toolbar">
        <h1>Invoices</h1>
        <label>
          Status{' '}
          <select value={filter} onChange={(e) => setFilter(e.target.value as InvoiceStatus | 'ALL')}>
            <option value="ALL">All</option>
            {ALL_STATUSES.map((status) => (
              <option key={status} value={status}>
                {STATUS_LABELS[status]}
              </option>
            ))}
          </select>
        </label>
      </div>
      {shown.length === 0 ? (
        <p>No invoices{filter === 'ALL' ? ' yet' : ' with this status'}.</p>
      ) : (
        <div className="table-scroll">
          <table>
            <thead>
              <tr>
                <th>Number</th>
                <th>Seller</th>
                <th className="number">Total</th>
                <th>Status</th>
                <th>Uploaded by</th>
                <th>Uploaded</th>
              </tr>
            </thead>
            <tbody>
              {shown.map((invoice) => (
                <tr key={invoice.id}>
                  <td>
                    <a href={links.invoice(invoice.id)}>{invoice.number ?? '(no number)'}</a>
                  </td>
                  <td>{text(invoice.sellerName)}</td>
                  <td className="number">{money(invoice.grossTotal, invoice.currency)}</td>
                  <td>
                    <StatusBadge status={invoice.status} />
                  </td>
                  <td>{text(invoice.uploadedBy)}</td>
                  <td>{dateTime(invoice.uploadedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <p className="hint">The newest 100 invoices.</p>
    </>
  );
}
