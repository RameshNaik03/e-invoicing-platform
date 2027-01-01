import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api';
import { dashboard, DEMO, invoice, uploader } from '../testData';
import { DashboardPage } from './DashboardPage';

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe('DashboardPage', () => {
  it('shows database-backed metrics, German amounts, and a text alternative for the chart', async () => {
    const data = dashboard({
      invoiceCount: 4,
      previousInvoiceCount: 0,
      waitingForApproval: 3,
      invoicesWithProblems: 1,
      invoicesWithoutProblems: 3,
      recentInvoices: [invoice({ invoiceFormat: 'UNKNOWN' })],
      invoicesPerDay: [{
        date: '2026-12-31',
        byStatus: [
          { status: 'READY_FOR_APPROVAL', count: 1 },
          { status: 'NEEDS_REVIEW', count: 0 },
          { status: 'APPROVED', count: 0 },
          { status: 'REJECTED', count: 0 },
        ],
      }],
    });
    vi.spyOn(api, 'dashboard').mockResolvedValue(data);
    render(<DashboardPage me={uploader} />);

    expect(await screen.findByText('4 more; no previous invoices to compare')).toBeTruthy();
    expect(screen.queryByText(/%/)).toBeNull();
    expect(screen.getByText((content) => content.startsWith('1.190,00'))).toBeTruthy();
    expect(screen.getByText('Format: Unknown')).toBeTruthy();
    expect(screen.getByRole('img', { name: /Invoices uploaded per day/ })).toBeTruthy();
    expect(screen.getByRole('table').textContent).toContain('Waiting for approval');
    expect(screen.getByRole('table').textContent).toContain('31.12.2026');
    expect(screen.getByRole('link', { name: 'Upload invoice' })).toBeTruthy();
  });

  it('draws the chart at the width of the screen, so its labels stay readable', async () => {
    vi.stubGlobal('ResizeObserver', class {
      constructor(private readonly report: (entries: { contentRect: { width: number } }[]) => void) {}
      observe() {
        this.report([{ contentRect: { width: 335 } }]);
      }
      disconnect() {}
    });
    vi.spyOn(api, 'dashboard').mockResolvedValue(dashboard({
      invoiceCount: 1,
      invoicesPerDay: [{ date: '2026-12-31', byStatus: [{ status: 'APPROVED', count: 1 }] }],
    }));
    render(<DashboardPage me={uploader} />);

    const chart = await screen.findByRole('img', { name: /Invoices uploaded per day/ });
    await waitFor(() => expect(chart.getAttribute('viewBox')).toBe('0 0 335 260'));
  });

  it('loads another supported period when selected', async () => {
    const load = vi.spyOn(api, 'dashboard').mockResolvedValue(dashboard());
    render(<DashboardPage me={uploader} />);

    await userEvent.click(await screen.findByRole('button', { name: '30 days' }));

    expect(load).toHaveBeenLastCalledWith(30);
  });

  it('shows an explicit empty state when there are no invoices', async () => {
    vi.spyOn(api, 'dashboard').mockResolvedValue(dashboard());
    render(<DashboardPage me={uploader} demo={DEMO} />);

    expect(await screen.findByRole('heading', { name: 'No invoices yet' })).toBeTruthy();
    expect(screen.getByText('No invoices to validate in this period.')).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Create a sample invoice' })).toBeTruthy();
  });
});
