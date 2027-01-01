import { useEffect, useRef, useState } from 'react';
import { api, ApiError } from '../api';
import { day, dateTime, money, text } from '../format';
import { links } from '../router';
import {
  ALL_STATUSES,
  type AuditAction,
  type DashboardData,
  type DashboardDailyTotals,
  type DemoInfo,
  type InvoiceFormat,
  type InvoiceStatus,
  type Me,
} from '../types';

const STATUS_LABELS: Record<InvoiceStatus, string> = {
  READY_FOR_APPROVAL: 'Waiting for approval',
  NEEDS_REVIEW: 'Needs review',
  APPROVED: 'Approved',
  REJECTED: 'Rejected',
};

const STATUS_COLORS: Record<InvoiceStatus, string> = {
  READY_FOR_APPROVAL: '#4155a4',
  NEEDS_REVIEW: '#a53d3a',
  APPROVED: '#26705a',
  REJECTED: '#645084',
};

const FORMAT_LABELS: Record<InvoiceFormat, string> = {
  XRECHNUNG: 'XRechnung',
  ZUGFERD: 'ZUGFeRD',
  OTHER: 'Other',
  UNKNOWN: 'Unknown',
};

const ACTIVITY_LABELS: Record<AuditAction, string> = {
  INVOICE_UPLOADED: 'Invoice uploaded',
  INVOICE_APPROVED: 'Invoice approved',
  INVOICE_REJECTED: 'Invoice rejected',
  USER_CREATED: 'User created',
  USER_DISABLED: 'User disabled',
  LOGIN_FAILED: 'Failed login',
  INVOICE_EXPLAINED_BY_AI: 'Invoice explained',
  PDF_READ_BY_AI: 'PDF read',
  DRAFT_DISCARDED: 'Draft discarded',
  PASSWORD_RESET: 'Password reset',
};

export function DashboardPage({
  me,
  demo = null,
  onDashboardLoaded,
}: {
  me: Me;
  demo?: DemoInfo | null;
  onDashboardLoaded?: (data: DashboardData) => void;
}) {
  const [days, setDays] = useState<7 | 30 | 90>(7);
  const [data, setData] = useState<DashboardData | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    setError(null);
    setData(null);
    api.dashboard(days).then(
      (loaded) => {
        if (active) {
          setData(loaded);
          onDashboardLoaded?.(loaded);
        }
      },
      (failure) => {
        if (active) {
          setError(failure instanceof ApiError ? failure.message : 'Could not load the dashboard.');
        }
      },
    );
    return () => {
      active = false;
    };
  }, [days, onDashboardLoaded]);

  return (
    <>
      <div className="page-head dashboard-head">
        <div>
          <p className="eyebrow">Overview</p>
          <h1>Dashboard</h1>
          <p className="sub">{data?.companyName ?? me.companyName}</p>
        </div>
        <div className="period-control" role="group" aria-label="Reporting period">
          {([7, 30, 90] as const).map((period) => (
            <button
              type="button"
              key={period}
              className={days === period ? undefined : 'secondary'}
              aria-pressed={days === period}
              onClick={() => setDays(period)}
            >
              {period} days
            </button>
          ))}
        </div>
      </div>

      {error && <p className="error" role="alert">{error}</p>}
      {!data && !error && <p>Loading dashboard…</p>}
      {data && (
        <>
          <section className="metric-grid" aria-label="Invoice totals">
            <MetricCard
              title="Invoices"
              value={data.invoiceCount}
              detail={periodChange(data.invoiceCount, data.previousInvoiceCount)}
            />
            <MetricCard title="Waiting for approval" value={data.waitingForApproval} detail="Across your company" />
            <MetricCard title="With problems" value={data.invoicesWithProblems} detail="In this period" />
            <MetricCard title="Without problems" value={data.invoicesWithoutProblems} detail="In this period" />
          </section>

          {data.recentInvoices.length === 0 && (
            <section className="empty-state panel">
              <h2>No invoices yet</h2>
              <p>There are no invoices to show. Upload the first invoice to get started.</p>
              {me.roles.includes('UPLOADER') && <a className="button-link" href={links.upload}>Upload an invoice</a>}
            </section>
          )}
          <section className="panel chart-panel" aria-labelledby="activity-chart-heading">
            <div className="section-heading">
              <div>
                <h2 id="activity-chart-heading">Invoices per day</h2>
                <p className="hint">Grouped by their current status</p>
              </div>
            </div>
            <StatusChart days={data.invoicesPerDay} />
            <StatusLegend current={data.totalsByStatus} previous={data.previousTotalsByStatus} />
          </section>

          <div className="dashboard-columns">
            <section className="panel recent-panel" aria-labelledby="recent-invoices-heading">
              <div className="section-heading">
                <h2 id="recent-invoices-heading">Recent invoices</h2>
                <a href={links.invoices}>View all</a>
              </div>
              {data.recentInvoices.length === 0 ? (
                <p className="hint">No recent invoices.</p>
              ) : (
                <ul className="recent-invoices">
                  {data.recentInvoices.map((invoice) => (
                    <li key={invoice.id}>
                      <a className="recent-invoice-link" href={links.invoice(invoice.id)}>
                        <span className="recent-invoice-main">
                          <strong>{text(invoice.sellerName)}</strong>
                          <span>Invoice {text(invoice.number)} · {dateTime(invoice.uploadedAt)}</span>
                          <span>Format: {FORMAT_LABELS[invoice.invoiceFormat]}</span>
                        </span>
                        <span className="recent-invoice-side">
                          <strong>{money(invoice.grossTotal, invoice.currency)}</strong>
                          <StatusLabel status={invoice.status} />
                        </span>
                      </a>
                    </li>
                  ))}
                </ul>
              )}
            </section>

            <div className="dashboard-side">
              <ValidationOverview withProblems={data.invoicesWithProblems} withoutProblems={data.invoicesWithoutProblems} />
              {me.roles.includes('UPLOADER') && (
                <section className="panel upload-card" aria-labelledby="upload-card-heading">
                  <h2 id="upload-card-heading">Upload an invoice</h2>
                  <p>Add an invoice for validation and approval.</p>
                  <a className="button-link" href={links.upload}>{demo ? 'Create a sample invoice' : 'Upload invoice'}</a>
                </section>
              )}
              {me.roles.includes('ADMIN') && (
                <section className="panel activity-panel" aria-labelledby="recent-activity-heading">
                  <div className="section-heading">
                    <h2 id="recent-activity-heading">Recent activity</h2>
                    <a href={links.audit}>Audit history</a>
                  </div>
                  {data.recentActivity.length === 0 ? (
                    <p className="hint">No recent activity.</p>
                  ) : (
                    <ul className="activity-list">
                      {data.recentActivity.map((event) => (
                        <li key={event.id}>
                          <strong>{ACTIVITY_LABELS[event.action]}</strong>
                          <span>{event.actor} · {dateTime(event.occurredAt)}</span>
                          {event.invoiceId && <a href={links.invoice(event.invoiceId)}>Open invoice</a>}
                        </li>
                      ))}
                    </ul>
                  )}
                </section>
              )}
            </div>
          </div>
        </>
      )}
    </>
  );
}

function MetricCard({ title, value, detail }: { title: string; value: number; detail: string }) {
  return (
    <article className="metric-card">
      <h2>{title}</h2>
      <p className="metric-value">{new Intl.NumberFormat('de-DE').format(value)}</p>
      <p className="metric-detail">{detail}</p>
    </article>
  );
}

function periodChange(current: number, previous: number): string {
  if (previous === 0) {
    return current === 0 ? 'No invoices in the previous period' : `${current} more; no previous invoices to compare`;
  }
  const change = current - previous;
  const percentage = Math.round((change / previous) * 100);
  const signedChange = change > 0 ? `+${change}` : `${change}`;
  const signedPercentage = percentage > 0 ? `+${percentage}` : `${percentage}`;
  return `${signedChange} (${signedPercentage}%) vs previous period`;
}

function StatusChart({ days }: { days: DashboardDailyTotals[] }) {
  const wrap = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(900);
  const height = 260;
  const left = 48;
  const right = 12;
  const top = 12;
  const bottom = 40;
  const graphWidth = width - left - right;
  const graphHeight = height - top - bottom;
  const totals = days.map((day) => day.byStatus.reduce((sum, status) => sum + status.count, 0));
  const maxTotal = Math.max(1, ...totals);
  const step = graphWidth / Math.max(1, days.length);
  const barWidth = Math.max(2, step * 0.72);
  const y = (value: number) => top + graphHeight - (value / maxTotal) * graphHeight;
  const labels = new Set([0, Math.floor((days.length - 1) / 2), days.length - 1]);

  // Drawn at the width it really has, so the labels are as readable on a phone as on a big screen.
  useEffect(() => {
    if (!wrap.current || typeof ResizeObserver === 'undefined') {
      return;
    }
    const observer = new ResizeObserver(([entry]) => setWidth(Math.max(240, Math.round(entry.contentRect.width))));
    observer.observe(wrap.current);
    return () => observer.disconnect();
  }, []);

  return (
    <div className="chart-wrap" ref={wrap}>
      <svg className="dashboard-chart" viewBox={`0 0 ${width} ${height}`} role="img" aria-labelledby="chart-title chart-description">
        <title id="chart-title">Invoices uploaded per day, stacked by current status</title>
        <desc id="chart-description">
          A bar chart for the selected period. A screen-reader table with each day and status count follows.
        </desc>
        {[0, maxTotal].map((tick) => (
          <g key={tick}>
            <line x1={left} x2={width - right} y1={y(tick)} y2={y(tick)} className="chart-gridline" />
            <text x={left - 10} y={y(tick) + 4} textAnchor="end" className="chart-axis-label">{tick}</text>
          </g>
        ))}
        {days.map((item, index) => {
          let stack = 0;
          return (
            <g key={item.date}>
              {ALL_STATUSES.map((status) => {
                const count = item.byStatus.find((entry) => entry.status === status)?.count ?? 0;
                const segmentHeight = (count / maxTotal) * graphHeight;
                const rect = count > 0 ? (
                  <rect
                    key={status}
                    x={left + index * step + (step - barWidth) / 2}
                    y={y(stack + count)}
                    width={barWidth}
                    height={segmentHeight}
                    fill={STATUS_COLORS[status]}
                  />
                ) : null;
                stack += count;
                return rect;
              })}
              {labels.has(index) && (
                <text x={Math.min(left + index * step + step / 2, width - 36)} y={height - 12} textAnchor="middle" className="chart-axis-label">
                  {day(`${item.date}T12:00:00+01:00`)}
                </text>
              )}
            </g>
          );
        })}
      </svg>
      <table className="sr-only">
        <caption>Daily invoice counts by current status</caption>
        <thead>
          <tr><th scope="col">Date</th>{ALL_STATUSES.map((status) => <th key={status} scope="col">{STATUS_LABELS[status]}</th>)}</tr>
        </thead>
        <tbody>
          {days.map((item) => (
            <tr key={item.date}>
              <th scope="row">{day(`${item.date}T12:00:00+01:00`)}</th>
              {ALL_STATUSES.map((status) => (
                <td key={status}>{item.byStatus.find((entry) => entry.status === status)?.count ?? 0}</td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function StatusLegend({
  current,
  previous,
}: {
  current: DashboardData['totalsByStatus'];
  previous: DashboardData['previousTotalsByStatus'];
}) {
  return (
    <ul className="status-legend" aria-label="Invoice statuses">
      {ALL_STATUSES.map((status) => (
        <li key={status}>
          <span className="legend-swatch" style={{ backgroundColor: STATUS_COLORS[status] }} aria-hidden="true" />
          <span>
            {STATUS_LABELS[status]}: {current.find((entry) => entry.status === status)?.count ?? 0}
            {' · '}
            {statusChange(
              current.find((entry) => entry.status === status)?.count ?? 0,
              previous.find((entry) => entry.status === status)?.count ?? 0,
            )}
          </span>
        </li>
      ))}
    </ul>
  );
}

function statusChange(current: number, previous: number): string {
  const change = current - previous;
  if (previous === 0) {
    return change === 0 ? 'no previous invoices' : `${change > 0 ? '+' : ''}${change} vs no previous invoices`;
  }
  const percentage = Math.round((change / previous) * 100);
  return `${change > 0 ? '+' : ''}${change} (${percentage > 0 ? '+' : ''}${percentage}%)`;
}

function StatusLabel({ status }: { status: InvoiceStatus }) {
  return <span className={`status-label status-${status.toLowerCase()}`}>{STATUS_LABELS[status]}</span>;
}

function ValidationOverview({ withProblems, withoutProblems }: { withProblems: number; withoutProblems: number }) {
  const total = withProblems + withoutProblems;
  const cleanPercent = total === 0 ? 0 : (withoutProblems / total) * 100;
  return (
    <section className="panel validation-panel" aria-labelledby="validation-heading">
      <h2 id="validation-heading">Validation overview</h2>
      {total === 0 ? (
        <p className="hint">No invoices to validate in this period.</p>
      ) : (
        <>
          <div className="validation-bar" role="img" aria-label={`${withoutProblems} without problems, ${withProblems} with problems`}>
            <span style={{ width: `${cleanPercent}%` }} />
          </div>
          <dl className="validation-counts">
            <div><dt>Without problems</dt><dd>{withoutProblems}</dd></div>
            <div><dt>With problems</dt><dd>{withProblems}</dd></div>
          </dl>
        </>
      )}
    </section>
  );
}
