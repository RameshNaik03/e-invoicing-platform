import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { api, ApiError } from '../api';
import { App } from '../App';
import { DEMO, dashboard, invoice, jsonResponse } from '../testData';
import { SampleInvoicePage } from './SampleInvoicePage';

beforeEach(() => {
  window.location.hash = '#/upload';
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

/** The whole app, logged in as an uploader, on a server that is or is not a demo. */
function renderApp(demo: object) {
  vi.stubGlobal(
    'fetch',
    vi.fn<typeof fetch>(async (input) => {
      const path = String(input);
      if (path === '/api/demo') return jsonResponse(200, demo);
      if (path === '/api/me') {
        return jsonResponse(200, { username: 'demo-uploader', roles: ['UPLOADER'], companyName: 'Example Company' });
      }
      if (path.startsWith('/api/dashboard')) return jsonResponse(200, dashboard());
      return jsonResponse(200, {});
    }),
  );
  render(<App />);
}

describe('SampleInvoicePage', () => {
  it.each([
    ['Correct invoice', 'CORRECT'],
    ['Wrong VAT', 'WRONG_VAT'],
    ['Missing fields', 'MISSING_FIELDS'],
  ])('creates "%s" and opens it', async (label, kind) => {
    const createSample = vi.spyOn(api, 'createSample').mockResolvedValue(invoice());
    render(<SampleInvoicePage />);

    await userEvent.click(screen.getByRole('button', { name: label }));

    expect(createSample).toHaveBeenCalledWith(kind);
    expect(window.location.hash).toBe('#/invoices/11111111-2222-3333-4444-555555555555');
  });

  it('shows the message when the hourly limit is reached', async () => {
    const message = 'The demo can create 60 sample invoices per hour, for all visitors together. Try again in 5 minutes.';
    vi.spyOn(api, 'createSample').mockRejectedValue(new ApiError(429, message));
    render(<SampleInvoicePage />);

    await userEvent.click(screen.getByRole('button', { name: 'Correct invoice' }));

    expect((await screen.findByRole('alert')).textContent).toBe(message);
  });

  it('replaces the upload form on a demo server', async () => {
    renderApp(DEMO);
    expect(await screen.findByRole('heading', { name: 'Create a sample invoice' })).toBeTruthy();
    expect(screen.queryByLabelText('File')).toBeNull();
    expect(screen.getByRole('navigation', { name: 'Main' }).textContent).toContain('Upload samples');
  });

  it('is not shown on a normal server', async () => {
    renderApp({ demo: false });
    expect(await screen.findByLabelText('File')).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Wrong VAT' })).toBeNull();
  });
});
