import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api';
import { approver, DEMO, finding, invoice, uploader } from '../testData';
import { InvoiceDetailPage } from './InvoiceDetailPage';

const ID = '11111111-2222-3333-4444-555555555555';

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('InvoiceDetailPage', () => {
  it('lets the approver open the PDF of an invoice read by AI', async () => {
    vi.spyOn(api, 'invoice').mockResolvedValue(invoice({ source: 'AI_CONFIRMED' }));
    vi.spyOn(api, 'history').mockResolvedValue([]);
    render(<InvoiceDetailPage me={approver} id={ID} aiEnabled={false} />);

    const links = await screen.findAllByRole('link', { name: 'Open the PDF' });
    expect(links.length).toBe(2); // in the AI note and next to the facts
    for (const link of links) {
      expect(link.getAttribute('href')).toBe(`/api/invoices/${ID}/file`);
    }
  });

  it('offers an XML invoice as a download', async () => {
    vi.spyOn(api, 'invoice').mockResolvedValue(invoice({ source: 'XML' }));
    vi.spyOn(api, 'history').mockResolvedValue([]);
    render(<InvoiceDetailPage me={approver} id={ID} aiEnabled={false} />);

    const link = await screen.findByRole('link', { name: 'Download the XML' });
    expect(link.getAttribute('href')).toBe(`/api/invoices/${ID}/file`);
    expect(screen.queryByRole('link', { name: 'Open the PDF' })).toBeNull();
  });

  it('shows the prepared example instead of asking the AI in the demo', async () => {
    vi.spyOn(api, 'invoice').mockResolvedValue(invoice({ status: 'NEEDS_REVIEW', findings: [finding('BR-CO-17')] }));
    vi.spyOn(api, 'history').mockResolvedValue([]);
    const explanation = vi.spyOn(api, 'explanation');
    render(<InvoiceDetailPage me={approver} id={ID} aiEnabled={false} demo={DEMO} />);

    expect(await screen.findByText('Example of an AI explanation, prepared in advance')).toBeTruthy();
    expect(explanation).not.toHaveBeenCalled();
    expect(screen.queryByRole('button', { name: 'Explain with AI' })).toBeNull();
  });

  it.each([
    ['an approver who can decide', approver, invoice(), 'Your decision'],
    ['the uploader', uploader, invoice(), 'Decision'],
    ['anyone after the decision', approver, invoice({ status: 'APPROVED', decidedBy: 'ben' }), 'Decision'],
  ])('tells %s whose turn it is', async (_who, me, shown, heading) => {
    vi.spyOn(api, 'invoice').mockResolvedValue(shown);
    vi.spyOn(api, 'history').mockResolvedValue([]);
    render(<InvoiceDetailPage me={me} id={ID} aiEnabled={false} />);

    expect(await screen.findByRole('heading', { name: heading })).toBeTruthy();
  });

  it('explains the problem in one sentence with the numbers', async () => {
    const message = 'VAT at 19% should be 87.78, but the invoice says 69.30.';
    vi.spyOn(api, 'invoice').mockResolvedValue(
      invoice({ status: 'NEEDS_REVIEW', findings: [finding('BR-CO-17', { message, actual: 69.3, expected: 87.78 })] }),
    );
    vi.spyOn(api, 'history').mockResolvedValue([]);
    render(<InvoiceDetailPage me={approver} id={ID} aiEnabled={false} demo={DEMO} />);

    expect(
      await screen.findByText('VAT at 19% is 69,30 € on the invoice, but it should be 87,78 €.'),
    ).toBeTruthy();
  });

  const NEXT_STEP = 'Next step: log out and log in as demo-approver to decide';

  it.each([
    ['the uploader in the demo', uploader, DEMO, invoice(), true],
    ['the approver in the demo', approver, DEMO, invoice(), false],
    ['the uploader after the decision', uploader, DEMO, invoice({ status: 'APPROVED', decidedBy: 'ben' }), false],
    ['the uploader outside the demo', uploader, null, invoice(), false],
  ])('shows the next step only to the uploader of an open demo invoice: %s', async (_who, me, demo, shown, visible) => {
    vi.spyOn(api, 'invoice').mockResolvedValue(shown);
    vi.spyOn(api, 'history').mockResolvedValue([]);
    render(<InvoiceDetailPage me={me} id={ID} aiEnabled={false} demo={demo} />);

    await screen.findByText('History');
    expect(screen.queryByText(NEXT_STEP) !== null).toBe(visible);
  });

  it('tells the history in plain words', async () => {
    vi.spyOn(api, 'invoice').mockResolvedValue(invoice({ status: 'REJECTED', findings: [finding('BR-CO-17')] }));
    const event = { actor: 'anna', occurredAt: '2026-12-25T10:00:00Z', invoiceId: ID };
    vi.spyOn(api, 'history').mockResolvedValue([
      { ...event, id: 1, action: 'INVOICE_UPLOADED', details: 'Invoice X, status NEEDS_REVIEW, 1 finding(s)' },
      { ...event, id: 2, action: 'INVOICE_EXPLAINED_BY_AI', details: 'Written by claude-opus-5-6' },
      { ...event, id: 3, action: 'INVOICE_REJECTED', details: 'Wrong VAT amount' },
    ]);
    render(<InvoiceDetailPage me={approver} id={ID} aiEnabled={false} demo={DEMO} />);

    expect(await screen.findByText('Uploaded, 1 problem found')).toBeTruthy();
    expect(screen.getByText('Problems explained by AI')).toBeTruthy();
    expect(screen.getByText('Rejected: Wrong VAT amount')).toBeTruthy();
    expect(screen.queryByText(/NEEDS_REVIEW|finding\(s\)/)).toBeNull();
  });

  it('keeps who confirmed the values read by AI, and what they changed', async () => {
    vi.spyOn(api, 'invoice').mockResolvedValue(invoice({ source: 'AI_CONFIRMED' }));
    const note = 'Read by AI (fake-model), checked and confirmed by anna; changed: sellerTaxId';
    vi.spyOn(api, 'history').mockResolvedValue([
      {
        id: 1,
        actor: 'anna',
        occurredAt: '2026-12-25T10:00:00Z',
        invoiceId: ID,
        action: 'INVOICE_UPLOADED',
        details: `Invoice X, status READY_FOR_APPROVAL, 0 finding(s). ${note}`,
      },
    ]);
    render(<InvoiceDetailPage me={approver} id={ID} aiEnabled={false} />);

    expect(await screen.findByText('Uploaded, no problems found')).toBeTruthy();
    expect(screen.getByText(note)).toBeTruthy();
  });
});
