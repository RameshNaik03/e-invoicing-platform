import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api, ApiError } from '../api';
import { draft, invoice, invoiceData, uploader } from '../testData';
import { DraftPage } from './DraftPage';

const DRAFT_ID = '99999999-8888-7777-6666-555555555555';

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('DraftPage', () => {
  it('shows the PDF, the values the AI read and its notes', async () => {
    vi.spyOn(api, 'draft').mockResolvedValue(draft());
    render(<DraftPage me={uploader} id={DRAFT_ID} />);

    expect(((await screen.findByLabelText(/^Invoice number/)) as HTMLInputElement).value).toBe('RE-2026-003');
    expect(screen.getByRole('note').textContent).toContain('The last character of the seller VAT ID is hard to read.');
    expect(screen.getByTitle('The PDF that was read').getAttribute('src')).toBe(`/api/drafts/${DRAFT_ID}/file`);
  });

  it('confirms exactly the values the person corrected', async () => {
    vi.spyOn(api, 'draft').mockResolvedValue(draft());
    const confirm = vi.spyOn(api, 'confirmDraft').mockResolvedValue(invoice({ source: 'AI_CONFIRMED' }));
    render(<DraftPage me={uploader} id={DRAFT_ID} />);

    const vatId = await screen.findByLabelText('Seller VAT ID');
    await userEvent.clear(vatId);
    await userEvent.type(vatId, 'DE000000001');
    await userEvent.click(screen.getByRole('button', { name: 'Confirm and check' }));

    expect(confirm).toHaveBeenCalledWith(DRAFT_ID, invoiceData({ sellerTaxId: 'DE000000001' }));
    expect(window.location.hash).toBe('#/invoices/11111111-2222-3333-4444-555555555555');
  });

  it('can remove and add lines', async () => {
    vi.spyOn(api, 'draft').mockResolvedValue(draft());
    const confirm = vi.spyOn(api, 'confirmDraft').mockResolvedValue(invoice());
    render(<DraftPage me={uploader} id={DRAFT_ID} />);

    await screen.findByLabelText('Line 2 itemName');
    await userEvent.click(screen.getAllByRole('button', { name: 'Remove' })[1]);
    await userEvent.click(screen.getByRole('button', { name: 'Add line' }));
    await userEvent.type(screen.getByLabelText('Line 2 itemName'), 'Stapler');
    await userEvent.click(screen.getByRole('button', { name: 'Confirm and check' }));

    const sent = confirm.mock.calls[0][1];
    expect(sent.lines.map((line) => line.itemName)).toEqual(['Desk lamp', 'Stapler']);
  });

  it('shows the server message when a value is unclear', async () => {
    vi.spyOn(api, 'draft').mockResolvedValue(draft());
    vi.spyOn(api, 'confirmDraft').mockRejectedValue(
      new ApiError(400, "Issue date: '10.12.2026' is not a date. Write it as YYYY-MM-DD, for example 2026-12-31."),
    );
    render(<DraftPage me={uploader} id={DRAFT_ID} />);

    await userEvent.click(await screen.findByRole('button', { name: 'Confirm and check' }));

    expect((await screen.findByRole('alert')).textContent).toContain("Issue date: '10.12.2026' is not a date.");
  });

  it('lets only the person who had the PDF read confirm it', async () => {
    vi.spyOn(api, 'draft').mockResolvedValue(draft({ createdBy: 'someone-else' }));
    render(<DraftPage me={uploader} id={DRAFT_ID} />);

    expect(await screen.findByText('Only someone-else, who had this PDF read, can confirm or discard it.')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Confirm and check' })).toBeNull();
    // Disabled through the surrounding fieldset, so check what the browser enforces, not the input's own flag.
    expect(screen.getByLabelText('Seller VAT ID').matches(':disabled')).toBe(true);
  });

  it('links a confirmed draft to its invoice', async () => {
    vi.spyOn(api, 'draft').mockResolvedValue(
      draft({ status: 'CONFIRMED', invoiceId: '11111111-2222-3333-4444-555555555555' }),
    );
    render(<DraftPage me={uploader} id={DRAFT_ID} />);

    const link = await screen.findByRole('link', { name: 'Open the invoice' });
    expect(link.getAttribute('href')).toBe('#/invoices/11111111-2222-3333-4444-555555555555');
    expect(screen.queryByRole('button', { name: 'Confirm and check' })).toBeNull();
  });
});
