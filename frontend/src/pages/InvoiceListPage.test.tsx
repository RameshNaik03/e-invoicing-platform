import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api';
import { finding, invoice } from '../testData';
import { InvoiceListPage } from './InvoiceListPage';

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

const INVOICES = [
  invoice({ id: 'a', number: 'A', status: 'NEEDS_REVIEW', findings: [finding('BR-CO-25'), finding('BR-DE-15')] }),
  invoice({ id: 'b', number: 'B', status: 'READY_FOR_APPROVAL' }),
  invoice({
    id: 'c',
    number: 'C',
    status: 'REJECTED',
    findings: [finding('BR-CO-17')],
    decidedBy: 'ben',
    decidedAt: '2026-12-25T10:00:00Z',
    decisionComment: 'Wrong VAT amount',
  }),
  invoice({ id: 'd', number: 'D', status: 'APPROVED', decidedBy: 'ben', decidedAt: '2026-12-25T10:00:00Z' }),
];

/** The text of the cells of every invoice row. */
function rows(): string[][] {
  return screen
    .getAllByRole('row')
    .slice(1)
    .map((row) => within(row).getAllByRole('cell').map((cell) => cell.textContent ?? ''));
}

describe('InvoiceListPage', () => {
  it('shows what the app checked and what a person decided', async () => {
    vi.spyOn(api, 'invoices').mockResolvedValue(INVOICES);
    render(<InvoiceListPage />);

    expect(await screen.findByText('The newest 100 invoices from your company.')).toBeTruthy();
    expect(screen.getAllByRole('columnheader').map((header) => header.textContent)).toEqual([
      'Invoice',
      'The app checked',
      'A person decides',
    ]);
    const cells = rows();
    expect(cells.map((row) => row[1])).toEqual([
      '2 problemsDue date and buyer reference missing',
      'All 6 checks passedNo problems found',
      '1 problemVAT is wrong',
      'All 6 checks passedNo problems found',
    ]);
    expect(cells[0][2]).toContain('Waiting');
    expect(cells[2][2]).toContain('Rejectedben: Wrong VAT amount');
    expect(cells[3][2]).toContain('Approvedben, 25.12.2026');
    expect(screen.getByRole('link', { name: 'A' }).getAttribute('href')).toBe('#/invoices/a');
    expect(rows()[0][0]).toContain('A · Format: ');
  });

  it.each([
    ['Waiting', ['A', 'B']],
    ['Approved', ['D']],
    ['Rejected', ['C']],
    ['All', ['A', 'B', 'C', 'D']],
  ])('filters by %s', async (name, expected) => {
    vi.spyOn(api, 'invoices').mockResolvedValue(INVOICES);
    render(<InvoiceListPage />);

    await userEvent.click(await screen.findByRole('button', { name }));

    expect(screen.getAllByRole('link').map((link) => link.textContent)).toEqual(expected);
    expect(screen.getByRole('button', { name }).getAttribute('aria-pressed')).toBe('true');
  });
});
