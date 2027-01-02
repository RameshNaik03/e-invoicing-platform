import { useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { InvoiceTable } from '../components/InvoiceTable';
import { type Invoice, type InvoiceView, PAGE_SIZE } from '../types';

const FILTERS: { label: string; view: InvoiceView }[] = [
  { label: 'All', view: 'ALL' },
  { label: 'Open', view: 'OPEN' },
  { label: 'Approved', view: 'APPROVED' },
  { label: 'Rejected', view: 'REJECTED' },
];

const PAGES = {
  all: { title: 'Invoices', about: 'All invoices of your company, the newest first.' },
  waiting: { title: 'Waiting for your decision', about: 'Your own uploads are not here. Another approver decides on them.' },
  problems: { title: 'Problems', about: 'All invoices in which the app found a problem, the newest first.' },
};

const EMPTY: Record<InvoiceView, string> = {
  ALL: 'No invoices yet.',
  OPEN: 'No open invoices.',
  WAITING: 'No invoices wait for your decision.',
  PROBLEMS: 'No invoices with problems.',
  APPROVED: 'No approved invoices.',
  REJECTED: 'No rejected invoices.',
};

/** The server filters, so an old invoice is found however many newer ones there are. */
export function InvoiceListPage({ view: page = 'all' }: { view?: 'all' | 'waiting' | 'problems' }) {
  const [filter, setFilter] = useState<InvoiceView>('ALL');
  const view: InvoiceView = page === 'waiting' ? 'WAITING' : page === 'problems' ? 'PROBLEMS' : filter;
  const [list, setList] = useState<{ view: InvoiceView; invoices: Invoice[]; more: boolean } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let active = true;
    setError(null);
    api.invoices(view).then(
      (invoices) => active && setList({ view, invoices, more: invoices.length === PAGE_SIZE }),
      (failure) => active && setError(problem(failure)),
    );
    return () => {
      active = false;
    };
  }, [view]);

  async function showMore(shown: Invoice[]) {
    setBusy(true);
    setError(null);
    try {
      const next = await api.invoices(view, shown[shown.length - 1].id);
      // If the filter changed in the meantime, this answer belongs to another list.
      setList((current) =>
        current?.view === view
          ? { view, invoices: [...current.invoices, ...next], more: next.length === PAGE_SIZE }
          : current,
      );
    } catch (failure) {
      setError(problem(failure));
    } finally {
      setBusy(false);
    }
  }

  const current = list?.view === view ? list : null;
  return (
    <>
      <h1>{PAGES[page].title}</h1>
      <p>{PAGES[page].about}</p>
      {page === 'all' && (
        <div className="filters" role="group" aria-label="Show">
          {FILTERS.map((option) => (
            <button
              key={option.view}
              type="button"
              className={option.view === filter ? undefined : 'secondary'}
              aria-pressed={option.view === filter}
              onClick={() => setFilter(option.view)}
            >
              {option.label}
            </button>
          ))}
        </div>
      )}
      {!current && !error && <p>Loading…</p>}
      {current && current.invoices.length === 0 && <p>{EMPTY[view]}</p>}
      {current && current.invoices.length > 0 && (
        <InvoiceTable invoices={current.invoices} label={PAGES[page].title} showDecision={page !== 'waiting'} />
      )}
      {error && <p className="error" role="alert">{error}</p>}
      {current?.more && (
        <button type="button" className="secondary" disabled={busy} onClick={() => showMore(current.invoices)}>
          {busy ? 'Loading…' : 'Show more'}
        </button>
      )}
    </>
  );
}

function problem(failure: unknown): string {
  return failure instanceof ApiError ? failure.message : 'Could not load the invoices.';
}
