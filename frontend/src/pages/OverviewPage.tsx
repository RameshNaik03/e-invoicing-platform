import { useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { InvoiceTable, StatusLabel } from '../components/InvoiceTable';
import { SampleButtons } from '../components/SampleButtons';
import { UploadForm } from '../components/UploadForm';
import { dateTime, text } from '../format';
import { links } from '../router';
import type { DashboardData, DemoInfo, Invoice, InvoiceStatus, Me } from '../types';

const number = (value: number) => new Intl.NumberFormat('de-DE').format(value);

const invoicesWait = (count: number) =>
  count === 0 ? 'No invoices wait' : count === 1 ? '1 invoice waits' : `${number(count)} invoices wait`;

export function OverviewPage({ me, demo = null, aiEnabled = false, onDashboardLoaded }: {
  me: Me;
  demo?: DemoInfo | null;
  aiEnabled?: boolean;
  onDashboardLoaded?: (data: DashboardData) => void;
}) {
  const [data, setData] = useState<DashboardData | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    api.dashboard(30).then(
      (loaded) => {
        if (active) {
          setData(loaded);
          onDashboardLoaded?.(loaded);
        }
      },
      (failure) => {
        if (active) {
          setError(failure instanceof ApiError ? failure.message : 'Could not load the overview.');
        }
      },
    );
    return () => {
      active = false;
    };
  }, [onDashboardLoaded]);

  if (error) {
    return <p className="error" role="alert">{error}</p>;
  }
  if (!data) {
    return <p>Loading…</p>;
  }

  const approver = me.roles.includes('APPROVER');
  const uploader = me.roles.includes('UPLOADER');
  const waiting = approver ? data.waitingForYou : data.waitingForApproval;
  const own = approver ? data.waitingForApproval - data.waitingForYou : 0;

  return (
    <>
      <h1>{invoicesWait(waiting)} for {approver ? 'your decision' : 'an approver'}</h1>
      {/* On a phone the box to add an invoice comes after the whole table. */}
      {uploader && <p className="only-phone"><a href={links.upload}>{demo ? 'Create a sample invoice' : 'Add an invoice'}</a></p>}
      <div className="with-side">
        <div>
          {data.openInvoices.length > 0 ? (
            <InvoiceTable invoices={data.openInvoices} label="Waiting invoices" />
          ) : (
            <p>
              {uploader
                ? 'Add an invoice to start.'
                : demo
                  ? 'Log out and start as uploader to create a sample invoice.'
                  : 'New invoices appear here after an uploader adds them.'}
            </p>
          )}
          {waiting > data.openInvoices.length && (
            <p>
              These are the {data.openInvoices.length} most urgent ones.{' '}
              <a href={approver ? links.waiting : links.invoices}>
                {approver ? `Show all ${number(waiting)}` : 'Show all invoices'}
              </a>
            </p>
          )}
          {own > 0 && (
            <p className="hint">
              {own === 1 ? '1 invoice you uploaded waits' : `${number(own)} invoices you uploaded wait`} for another approver.
            </p>
          )}
        </div>
        <aside className="side" aria-label="More">
          {uploader && (
            <section className="panel" aria-labelledby="add-heading">
              <h2 id="add-heading">Add an invoice</h2>
              {demo ? <SampleButtons /> : <UploadForm aiEnabled={aiEnabled} />}
            </section>
          )}
          <LastThirtyDays data={data} />
          <LastDecisions invoices={data.lastDecisions} />
        </aside>
      </div>
    </>
  );
}

/** One bar for the invoices added in the last 30 days, by what became of them. The numbers are also there as text. */
function LastThirtyDays({ data }: { data: DashboardData }) {
  const count = (...statuses: InvoiceStatus[]) =>
    data.totalsByStatus.filter((total) => statuses.includes(total.status)).reduce((sum, total) => sum + total.count, 0);
  const parts = [
    { name: 'Open', className: 'open', count: count('READY_FOR_APPROVAL', 'NEEDS_REVIEW') },
    { name: 'Approved', className: 'approved', count: count('APPROVED') },
    { name: 'Rejected', className: 'rejected', count: count('REJECTED') },
  ];
  const total = parts.reduce((sum, part) => sum + part.count, 0);
  return (
    <section className="panel" aria-labelledby="days-heading">
      <h2 id="days-heading">Last 30 days</h2>
      {total === 0 ? (
        <p>No invoices were added.</p>
      ) : (
        <>
          <p>{total === 1 ? '1 invoice was added.' : `${number(total)} invoices were added.`}</p>
          <div className="bar" aria-hidden="true">
            {parts.filter((part) => part.count > 0).map((part) => (
              <span key={part.name} className={part.className} style={{ flexGrow: part.count }} />
            ))}
          </div>
          <ul className="bar-legend">
            {parts.map((part) => (
              <li key={part.name}>
                <span className={`swatch ${part.className}`} aria-hidden="true" />
                {part.name}: {number(part.count)}
              </li>
            ))}
          </ul>
        </>
      )}
    </section>
  );
}

function LastDecisions({ invoices }: { invoices: Invoice[] }) {
  return (
    <section className="panel" aria-labelledby="decisions-heading">
      <h2 id="decisions-heading">Last decisions</h2>
      {invoices.length === 0 ? (
        <p>No decisions yet.</p>
      ) : (
        <ul className="decisions">
          {invoices.map((invoice) => (
            <li key={invoice.id}>
              <StatusLabel status={invoice.status === 'APPROVED' ? 'APPROVED' : 'REJECTED'} />{' '}
              <a href={links.invoice(invoice.id)}>{invoice.sellerName ?? invoice.number ?? '(no seller name)'}</a>
              <div className="hint">{text(invoice.decidedBy)}, {dateTime(invoice.decidedAt)}</div>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
