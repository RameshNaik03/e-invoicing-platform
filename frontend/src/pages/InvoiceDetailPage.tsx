import { useCallback, useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { DecisionPanel } from '../components/DecisionPanel';
import { ExplanationPanel } from '../components/ExplanationPanel';
import { StatusBadge } from '../components/StatusBadge';
import { dateTime, money, text } from '../format';
import { links } from '../router';
import type { AuditEvent, DemoInfo, Invoice, Me } from '../types';

const ACTION_LABELS: Record<string, string> = {
  INVOICE_UPLOADED: 'Uploaded',
  INVOICE_APPROVED: 'Approved',
  INVOICE_REJECTED: 'Rejected',
  INVOICE_EXPLAINED_BY_AI: 'Explained by AI',
};

interface Props {
  me: Me;
  id: string;
  aiEnabled: boolean;
  demo?: DemoInfo | null;
}

export function InvoiceDetailPage({ me, id, aiEnabled, demo = null }: Props) {
  const [invoice, setInvoice] = useState<Invoice | null>(null);
  const [history, setHistory] = useState<AuditEvent[]>([]);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(() => {
    Promise.all([api.invoice(id), api.history(id)]).then(
      ([loaded, events]) => {
        setInvoice(loaded);
        setHistory(events);
      },
      (e) => setError(e instanceof ApiError ? e.message : 'Could not load the invoice.'),
    );
  }, [id]);

  useEffect(load, [load]);

  if (error) {
    return <p className="error" role="alert">{error}</p>;
  }
  if (!invoice) {
    return <p>Loading…</p>;
  }

  return (
    <>
      <p>
        <a href={links.invoices}>← All invoices</a>
      </p>
      <div className="toolbar">
        <h1>Invoice {invoice.number ?? '(no number)'}</h1>
        <StatusBadge status={invoice.status} />
      </div>
      {invoice.source === 'AI_CONFIRMED' && (
        <p className="note">
          <span className="badge badge-ai">Read by AI</span> These values were read from a plain PDF by AI and
          checked and confirmed by {text(invoice.uploadedBy)}. Compare them with the PDF before you approve.{' '}
          <a href={api.invoiceFileUrl(invoice.id)} target="_blank" rel="noopener noreferrer">
            Open the PDF
          </a>
        </p>
      )}

      <dl className="facts">
        <dt>Seller</dt>
        <dd>{text(invoice.sellerName)}</dd>
        <dt>Buyer</dt>
        <dd>{text(invoice.buyerName)}</dd>
        <dt>Issue date</dt>
        <dd>{text(invoice.issueDate)}</dd>
        <dt>Due date</dt>
        <dd>{text(invoice.dueDate)}</dd>
        <dt>Total without VAT</dt>
        <dd>{money(invoice.netTotal, invoice.currency)}</dd>
        <dt>VAT</dt>
        <dd>{money(invoice.vatTotal, invoice.currency)}</dd>
        <dt>Total with VAT</dt>
        <dd>{money(invoice.grossTotal, invoice.currency)}</dd>
        <dt>Uploaded</dt>
        <dd>
          {dateTime(invoice.uploadedAt)} by {text(invoice.uploadedBy)}
        </dd>
        <dt>Original file</dt>
        <dd>
          <a href={api.invoiceFileUrl(invoice.id)} target="_blank" rel="noopener noreferrer">
            {invoice.source === 'XML' ? 'Download the XML' : 'Open the PDF'}
          </a>
        </dd>
        {invoice.decidedBy && (
          <>
            <dt>Decided</dt>
            <dd>
              {dateTime(invoice.decidedAt)} by {invoice.decidedBy}
              {invoice.decisionComment && <>: “{invoice.decisionComment}”</>}
            </dd>
          </>
        )}
      </dl>

      <section className="panel" aria-label="Problems">
        <h2>Problems found</h2>
        {invoice.findings.length === 0 ? (
          <p>No problems found.</p>
        ) : (
          <ul className="findings">
            {invoice.findings.map((finding, index) => (
              <li key={index} className={finding.severity.toLowerCase()}>
                <code>{finding.code}</code> {finding.message}
              </li>
            ))}
          </ul>
        )}
      </section>

      {invoice.findings.length > 0 && <ExplanationPanel invoiceId={invoice.id} aiEnabled={aiEnabled} />}

      <DecisionPanel me={me} invoice={invoice} onDecided={load} demo={demo} />

      <section className="panel" aria-label="History">
        <h2>History</h2>
        <ol className="history">
          {history.map((event) => (
            <li key={event.id}>
              <strong>{ACTION_LABELS[event.action] ?? event.action}</strong> by {event.actor},{' '}
              {dateTime(event.occurredAt)}
              {event.details && <div className="hint">{event.details}</div>}
            </li>
          ))}
        </ol>
      </section>
    </>
  );
}
