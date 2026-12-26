import { type ReactNode, useCallback, useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { ChecksPanel } from '../components/ChecksPanel';
import { DecisionPanel } from '../components/DecisionPanel';
import { ExampleExplanation } from '../components/ExampleExplanation';
import { ExplanationPanel } from '../components/ExplanationPanel';
import { Person } from '../components/Person';
import { date, dateTime, money, text } from '../format';
import { isDecided, whyNoDecision } from '../rules';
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

  const decided = isDecided(invoice.status);
  const mayDecide = whyNoDecision(me, invoice) === null;
  const you = (username: string) => (username === me.username ? `${username} (you)` : username);

  return (
    <>
      <div className="page-head">
        <div>
          <h1>{invoice.sellerName ?? '(no seller name)'}</h1>
          <p className="sub">Invoice {invoice.number ?? '(no number)'}</p>
        </div>
        <div className="grand-total">
          <p className="sub">Total with VAT</p>
          <p className="big">{money(invoice.grossTotal, invoice.currency)}</p>
        </div>
      </div>
      {invoice.source === 'AI_CONFIRMED' && (
        <p className="note">
          <strong>Read by AI.</strong> These values were read from a plain PDF by AI and checked and confirmed by{' '}
          {text(invoice.uploadedBy)}. Compare them with the PDF before you approve.{' '}
          <a href={api.invoiceFileUrl(invoice.id)} target="_blank" rel="noopener noreferrer">
            Open the PDF
          </a>
        </p>
      )}

      <div className="halves">
        <ChecksPanel findings={invoice.findings} currency={invoice.currency}>
          {demo ? (
            <ExampleExplanation findings={invoice.findings} />
          ) : (
            invoice.findings.length > 0 && <ExplanationPanel invoiceId={invoice.id} aiEnabled={aiEnabled} />
          )}
        </ChecksPanel>

        <section className="half person-half" aria-label="Decision">
          <h2>{mayDecide ? 'You decide' : decided ? 'A person decided' : 'A person decides'}</h2>
          <p className="sub">The app never approves an invoice by itself.</p>
          <DecisionPanel me={me} invoice={invoice} onDecided={load} demo={demo} />

          <div className="people">
            <h3>Two people for every invoice</h3>
            <Person name={invoice.uploadedBy} title={invoice.uploadedBy ? you(invoice.uploadedBy) : 'Unknown'}>
              {demo ? 'Created' : 'Uploaded'} it on {dateTime(invoice.uploadedAt)}
            </Person>
            {decided && invoice.decidedBy ? (
              <Person name={invoice.decidedBy} title={you(invoice.decidedBy)}>
                {invoice.status === 'APPROVED' ? 'Approved' : 'Rejected'} it on {dateTime(invoice.decidedAt)}
                {invoice.decisionComment && <>: “{invoice.decisionComment}”</>}
              </Person>
            ) : (
              <Person name={mayDecide ? me.username : null} open title={mayDecide ? you(me.username) : 'An approver'}>
                Decision is still open
              </Person>
            )}
          </div>
        </section>
      </div>

      <dl className="panel facts">
        <Fact name="Issue date">{date(invoice.issueDate)}</Fact>
        <Fact name="Due date">{date(invoice.dueDate)}</Fact>
        <Fact name="Without VAT">{money(invoice.netTotal, invoice.currency)}</Fact>
        <Fact name="VAT">{money(invoice.vatTotal, invoice.currency)}</Fact>
        <Fact name="Buyer">{text(invoice.buyerName)}</Fact>
        <Fact name="Original file">
          <a href={api.invoiceFileUrl(invoice.id)} target="_blank" rel="noopener noreferrer">
            {invoice.source === 'XML' ? 'Download the XML' : 'Open the PDF'}
          </a>
        </Fact>
      </dl>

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

function Fact({ name, children }: { name: string; children: ReactNode }) {
  return (
    <div>
      <dt>{name}</dt>
      <dd>{children}</dd>
    </div>
  );
}
