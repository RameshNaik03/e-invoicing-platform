import { useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { dateTime, text } from '../format';
import { links } from '../router';
import type { AuditEvent } from '../types';

export function AuditHistoryPage() {
  const [events, setEvents] = useState<AuditEvent[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    api.auditEvents().then(
      setEvents,
      (failure) => setError(failure instanceof ApiError ? failure.message : 'Could not load the audit history.'),
    );
  }, []);

  return (
    <>
      <div className="page-head">
        <div>
          <p className="eyebrow">Administration</p>
          <h1>Audit history</h1>
          <p className="sub">Recent events for your company. This history cannot be changed or deleted.</p>
        </div>
      </div>
      {error && <p className="error" role="alert">{error}</p>}
      {!events && !error && <p>Loading audit history…</p>}
      {events && events.length === 0 && <p>No audit events yet.</p>}
      {events && events.length > 0 && (
        <section className="panel" aria-label="Audit history">
          <p className="hint">The newest 100 events.</p>
          <table className="stack" role="table">
            <thead role="rowgroup">
              <tr role="row">
                <th role="columnheader">When</th>
                <th role="columnheader">Who</th>
                <th role="columnheader">What</th>
                <th role="columnheader">Details</th>
              </tr>
            </thead>
            <tbody role="rowgroup">
              {events.map((event) => (
                <tr role="row" key={event.id}>
                  <td role="cell" data-label="When">{dateTime(event.occurredAt, { seconds: true })}</td>
                  <td role="cell" data-label="Who">{event.actor}</td>
                  <td role="cell" data-label="What">{event.action}</td>
                  <td role="cell" data-label="Details">
                    {text(event.details)}
                    {event.invoiceId && (
                      <>
                        {' '}
                        <a href={links.invoice(event.invoiceId)}>Open invoice</a>
                      </>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>
      )}
    </>
  );
}
