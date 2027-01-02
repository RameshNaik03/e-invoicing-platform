import { cleanup, render, screen, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api';
import { approver, DEMO, dashboard, finding, invoice, uploader } from '../testData';
import type { Me } from '../types';
import { OverviewPage } from './OverviewPage';

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

const both: Me = { ...approver, roles: ['UPLOADER', 'APPROVER'] };

describe('OverviewPage', () => {
  it.each([
    ['an approver', approver, 5, 7, '5 invoices wait for your decision'],
    ['an approver with one', approver, 1, 1, '1 invoice waits for your decision'],
    ['an approver with none', approver, 0, 2, 'No invoices wait for your decision'],
    ['someone who cannot decide', uploader, 0, 7, '7 invoices wait for an approver'],
  ])('counts for %s', async (_who, me, waitingForYou, waitingForApproval, headline) => {
    vi.spyOn(api, 'dashboard').mockResolvedValue(dashboard({ waitingForYou, waitingForApproval }));
    render(<OverviewPage me={me} />);
    expect(await screen.findByRole('heading', { level: 1, name: headline })).toBeTruthy();
  });

  it('shows what the check found with the wrong and the correct amount, and marks the problem', async () => {
    vi.spyOn(api, 'dashboard').mockResolvedValue(dashboard({
      waitingForYou: 2,
      waitingForApproval: 2,
      openInvoices: [
        invoice({ id: 'a', number: 'BD-5531', sellerName: 'Beispiel Druck GmbH', grossTotal: 531.3, findings: [finding('BR-CO-17', { actual: 69.3, expected: 87.78 })] }),
        invoice({ id: 'b' }),
      ],
    }));
    render(<OverviewPage me={approver} />);

    const rows = within(await screen.findByRole('table', { name: 'Waiting invoices' })).getAllByRole('row').slice(1);
    expect(within(rows[0]).getAllByRole('cell').map((cell) => cell.textContent)).toEqual([
      'Beispiel Druck GmbH BD-5531',
      'VAT is wrong69,30\u00a0€, should be 87,78\u00a0€',
      '31.12.2026',
      '531,30\u00a0€',
    ]);
    expect(within(rows[0]).getByRole('link').getAttribute('href')).toBe('#/invoices/a');
    expect(rows.map((row) => row.className)).toEqual(['has-problem', '']);
  });

  it('says so when more invoices wait than the table shows, and when own uploads wait', async () => {
    vi.spyOn(api, 'dashboard').mockResolvedValue(
      dashboard({ waitingForYou: 130, waitingForApproval: 132, openInvoices: [invoice()] }),
    );
    render(<OverviewPage me={both} />);
    expect((await screen.findByRole('link', { name: 'Show all 130' })).getAttribute('href')).toBe('#/waiting');
    expect(screen.getByText('2 invoices you uploaded wait for another approver.')).toBeTruthy();
  });

  it('offers to add an invoice only to uploaders, and only samples in the demo', async () => {
    vi.spyOn(api, 'dashboard').mockResolvedValue(dashboard());
    render(<OverviewPage me={uploader} />);
    expect(await screen.findByLabelText('File')).toBeTruthy();
    cleanup();

    render(<OverviewPage me={uploader} demo={DEMO} />);
    expect(await screen.findByRole('button', { name: 'Wrong VAT' })).toBeTruthy();
    expect(screen.queryByLabelText('File')).toBeNull();
    cleanup();

    render(<OverviewPage me={approver} demo={DEMO} />);
    await screen.findByRole('heading', { level: 1 });
    expect(screen.queryByRole('heading', { name: 'Add an invoice' })).toBeNull();
  });

  it('shows the last 30 days and the last decisions', async () => {
    const load = vi.spyOn(api, 'dashboard').mockResolvedValue(dashboard({
      totalsByStatus: [
        { status: 'READY_FOR_APPROVAL', count: 3 },
        { status: 'NEEDS_REVIEW', count: 2 },
        { status: 'APPROVED', count: 4 },
        { status: 'REJECTED', count: 1 },
      ],
      lastDecisions: [invoice({ status: 'REJECTED', decidedBy: 'ben', decidedAt: '2026-12-25T10:00:00Z' })],
    }));
    render(<OverviewPage me={approver} />);

    const days = within(await screen.findByRole('region', { name: 'Last 30 days' }));
    expect(days.getByText('10 invoices were added.')).toBeTruthy();
    expect(days.getAllByRole('listitem').map((item) => item.textContent)).toEqual(['Open: 5', 'Approved: 4', 'Rejected: 1']);
    expect(load).toHaveBeenCalledWith(30);
    const decisions = within(screen.getByRole('region', { name: 'Last decisions' }));
    expect(decisions.getByRole('listitem').textContent).toBe('Rejected Muster Büro GmbHben, 25.12.2026, 11:00');
  });
});
