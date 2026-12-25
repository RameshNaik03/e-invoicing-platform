import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api';
import { approver, invoice } from '../testData';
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
});
