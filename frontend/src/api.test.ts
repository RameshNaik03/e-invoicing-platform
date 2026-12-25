import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { api, ApiError, csrfToken, onUnauthorized } from './api';
import { jsonResponse } from './testData';

const fetchMock = vi.fn<typeof fetch>();

beforeEach(() => {
  vi.stubGlobal('fetch', fetchMock);
  document.cookie = 'XSRF-TOKEN=token-123; path=/';
});

afterEach(() => {
  fetchMock.mockReset();
  vi.unstubAllGlobals();
  document.cookie = 'XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/';
  onUnauthorized(() => {});
});

function sentHeaders(call = 0): Record<string, string> {
  return fetchMock.mock.calls[call][1]?.headers as Record<string, string>;
}

describe('api', () => {
  it('reads the CSRF token from its cookie', () => {
    expect(csrfToken()).toBe('token-123');
  });

  it('sends the CSRF token with changing requests only', async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse(200, [])).mockResolvedValueOnce(jsonResponse(200, {}));

    await api.invoices();
    await api.reject('11111111-2222-3333-4444-555555555555', 'Wrong buyer');

    expect(sentHeaders(0)['X-XSRF-TOKEN']).toBeUndefined();
    expect(sentHeaders(1)['X-XSRF-TOKEN']).toBe('token-123');
    expect(fetchMock.mock.calls[1][1]?.body).toBe('{"reason":"Wrong buyer"}');
    expect(fetchMock.mock.calls[1][1]?.credentials).toBe('same-origin');
  });

  it('never sends a Basic Authorization header: the browser uses the session cookie', async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse(200, { username: 'anna', roles: [] }));
    await api.me();
    expect(sentHeaders()['Authorization']).toBeUndefined();
  });

  it('shows the message the server sent', async () => {
    fetchMock.mockResolvedValueOnce(
      jsonResponse(403, { message: 'You uploaded this invoice, so another approver must decide on it.' }),
    );
    const error = await api.approve('11111111-2222-3333-4444-555555555555', '').catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).status).toBe(403);
    expect((error as ApiError).message).toBe('You uploaded this invoice, so another approver must decide on it.');
  });

  it('passes on the error code the screens act on', async () => {
    fetchMock.mockResolvedValueOnce(
      jsonResponse(400, { message: 'This PDF contains no invoice XML.', code: 'PDF_WITHOUT_INVOICE_DATA' }),
    );
    const error = (await api.upload(new File(['%PDF-'], 'a.pdf')).catch((e: unknown) => e)) as ApiError;
    expect(error.code).toBe('PDF_WITHOUT_INVOICE_DATA');
    expect(error.message).toBe('This PDF contains no invoice XML.');
  });

  it('treats a missing explanation as none, not as an error', async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse(404, {}));
    expect(await api.explanation('11111111-2222-3333-4444-555555555555')).toBeNull();
  });

  it('falls back to a plain message when the server sends none', async () => {
    fetchMock.mockResolvedValueOnce(new Response('<html>Bad gateway</html>', { status: 502 }));
    const error = (await api.invoices().catch((e: unknown) => e)) as ApiError;
    expect(error.message).toBe('Something went wrong (HTTP 502).');
  });

  it('reports an expired session, so the app can show the login page', async () => {
    const loggedOut = vi.fn();
    onUnauthorized(loggedOut);
    fetchMock.mockResolvedValueOnce(jsonResponse(401, { message: 'Please log in.' }));

    await expect(api.invoices()).rejects.toThrow('Please log in.');
    expect(loggedOut).toHaveBeenCalledOnce();
  });

  it('does not treat a wrong password as an expired session', async () => {
    const loggedOut = vi.fn();
    onUnauthorized(loggedOut);
    fetchMock.mockResolvedValueOnce(jsonResponse(401, { message: 'Wrong username or password.' }));

    await expect(api.login('anna', 'wrong')).rejects.toThrow('Wrong username or password.');
    expect(loggedOut).not.toHaveBeenCalled();
  });
});
