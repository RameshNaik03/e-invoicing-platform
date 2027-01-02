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

    expect((await screen.findAllByRole('columnheader')).map((header) => header.textContent)).toEqual([
      'Invoice',
      'What the check found',
      'Decision',
      'Due date',
      'Total',
    ]);
    const cells = rows();
    expect(cells.map((row) => row[1])).toEqual([
      'Due date and buyer reference missing',
      'No problems found',
      'VAT is wrong',
      'No problems found',
    ]);
    expect(cells[0][2]).toBe('Open');
    expect(cells[2][2]).toBe('Rejectedben, 25.12.2026Wrong VAT amount');
    expect(cells[3][2]).toBe('Approvedben, 25.12.2026');
    expect(screen.getByRole('link', { name: 'Muster Büro GmbH A' }).getAttribute('href')).toBe('#/invoices/a');
    expect(cells[0][0]).toBe('Muster Büro GmbH AXRechnung');
  });

  it.each([
    ['Open', 'OPEN'],
    ['Approved', 'APPROVED'],
    ['Rejected', 'REJECTED'],
  ])('lets the server filter by %s', async (name, view) => {
    const load = vi.spyOn(api, 'invoices').mockResolvedValue(INVOICES);
    render(<InvoiceListPage />);
    await screen.findByRole('table');
    expect(load).toHaveBeenLastCalledWith('ALL');

    await userEvent.click(screen.getByRole('button', { name }));

    expect(load).toHaveBeenLastCalledWith(view);
    expect(screen.getByRole('button', { name }).getAttribute('aria-pressed')).toBe('true');
  });

  it.each([
    ['waiting' as const, 'WAITING', 'No invoices wait for your decision.'],
    ['problems' as const, 'PROBLEMS', 'No invoices with problems.'],
  ])('asks the server for the page %s', async (page, view, empty) => {
    const load = vi.spyOn(api, 'invoices').mockResolvedValue([]);
    render(<InvoiceListPage view={page} />);
    expect(await screen.findByText(empty)).toBeTruthy();
    expect(load).toHaveBeenCalledWith(view);
  });

  it('shows more than 100 invoices step by step', async () => {
    const all = Array.from({ length: 130 }, (_, index) => invoice({ id: `id-${index}`, number: `N-${index}` }));
    const load = vi.spyOn(api, 'invoices').mockImplementation(async (_view, after) => {
      const start = after ? all.findIndex((one) => one.id === after) + 1 : 0;
      return all.slice(start, start + 100);
    });
    render(<InvoiceListPage view="waiting" />);
    await screen.findByRole('table');
    expect(rows().length).toBe(100);

    await userEvent.click(screen.getByRole('button', { name: 'Show more' }));

    expect(load).toHaveBeenLastCalledWith('WAITING', 'id-99');
    expect(rows().length).toBe(130);
    expect(screen.queryByRole('button', { name: 'Show more' })).toBeNull();
  });
});
