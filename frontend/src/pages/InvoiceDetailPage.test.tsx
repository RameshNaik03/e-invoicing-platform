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
    ['an approver who can decide', approver, invoice(), 'You decide'],
    ['the uploader', uploader, invoice(), 'A person decides'],
    ['anyone after the decision', approver, invoice({ status: 'APPROVED', decidedBy: 'ben' }), 'A person decided'],
  ])('tells %s whose turn it is', async (_who, me, shown, heading) => {
    vi.spyOn(api, 'invoice').mockResolvedValue(shown);
    vi.spyOn(api, 'history').mockResolvedValue([]);
    render(<InvoiceDetailPage me={me} id={ID} aiEnabled={false} />);

    expect(await screen.findByRole('heading', { name: heading })).toBeTruthy();
  });
});
