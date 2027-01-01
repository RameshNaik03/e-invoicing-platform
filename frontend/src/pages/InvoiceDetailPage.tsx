import { type ReactNode, useCallback, useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { problemCount } from '../checks';
import { ChecksPanel } from '../components/ChecksPanel';
import { DecisionPanel } from '../components/DecisionPanel';
import { ExampleExplanation } from '../components/ExampleExplanation';
import { ExplanationPanel } from '../components/ExplanationPanel';
import { Person } from '../components/Person';
import { date, dateTime, money, text } from '../format';
import { isDecided, whyNoDecision } from '../rules';
import type { AuditEvent, DemoInfo, Invoice, Me } from '../types';
import type { InvoiceFormat } from '../types';

const FORMAT_LABELS: Record<InvoiceFormat, string> = {
  XRECHNUNG: 'XRechnung',
  ZUGFERD: 'ZUGFeRD',
  OTHER: 'Other',
  UNKNOWN: 'Unknown',
};

/** One step of the history in plain words. The audit log itself keeps its exact text; admins see that one. */
function inPlainWords(event: AuditEvent, invoice: Invoice): string {
  const reason = event.details ? `: ${event.details}` : '';
  switch (event.action) {
    case 'INVOICE_UPLOADED':
      // The findings are saved with the upload and never change, so this is what was found at that moment.
      return `Uploaded, ${invoice.findings.length === 0 ? 'no problems' : problemCount(invoice.problemCount)} found`;
    case 'INVOICE_APPROVED':
      return `Approved${reason}`;
    case 'INVOICE_REJECTED':
      return `Rejected${reason}`;
    case 'INVOICE_EXPLAINED_BY_AI':
      return 'Problems explained by AI';
    default:
      return event.action;
  }
}

/** For values read by AI, the upload also says who confirmed them and what they changed. Approvers need to see that. */
function aiNote(event: AuditEvent): string | null {
  return event.action === 'INVOICE_UPLOADED' ? (event.details?.match(/Read by AI .*$/s)?.[0] ?? null) : null;
}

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
        <ChecksPanel findings={invoice.findings} total={invoice.problemCount} currency={invoice.currency}>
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
          {demo && !decided && invoice.uploadedBy === me.username && (
            <p className="decision-note">Next step: log out and log in as demo-approver to decide</p>
          )}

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
        <Fact name="Format">{FORMAT_LABELS[invoice.invoiceFormat]}</Fact>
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
              <strong>{inPlainWords(event, invoice)}</strong>
              <div className="hint">
                {event.actor}, {dateTime(event.occurredAt)}
              </div>
              {invoice.source === 'AI_CONFIRMED' && aiNote(event) && <div className="hint">{aiNote(event)}</div>}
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
