import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { api, ApiError } from '../api';
import { App } from '../App';
import { jsonResponse } from '../testData';
import { LoginPage } from './LoginPage';

const DEMO = {
  demo: true,
  users: { 'demo-uploader': 'creates sample invoices', 'demo-approver': 'approves or rejects them' },
  password: 'demo-password-2026',
};

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe('LoginPage', () => {
  it('fills in a demo login with one click', async () => {
    const login = vi.spyOn(api, 'login').mockResolvedValue({
      username: 'demo-uploader',
      roles: ['UPLOADER'],
      companyName: 'Example Company',
    });
    vi.spyOn(api, 'csrf').mockResolvedValue({ headerName: 'X-XSRF-TOKEN' });
    render(<LoginPage onLoggedIn={() => undefined} demo={DEMO} />);

    expect(screen.getByText('demo-password-2026')).toBeTruthy();
    await userEvent.click(screen.getByRole('button', { name: 'Use demo-uploader' }));
    await userEvent.click(screen.getByRole('button', { name: 'Log in' }));

    expect(login).toHaveBeenCalledWith('demo-uploader', 'demo-password-2026');
  });

  it('shows no demo logins on a normal server', () => {
    render(<LoginPage onLoggedIn={() => undefined} />);
    expect(screen.queryByRole('region', { name: 'Demo logins' })).toBeNull();
  });

  it('shows the message when too many logins failed', async () => {
    vi.spyOn(api, 'csrf').mockResolvedValue({ headerName: 'X-XSRF-TOKEN' });
    vi.spyOn(api, 'login').mockRejectedValue(
      new ApiError(429, 'Too many failed logins. Try again in 15 minutes.'),
    );
    render(<LoginPage onLoggedIn={() => undefined} />);

    await userEvent.type(screen.getByLabelText('Username'), 'anna');
    await userEvent.type(screen.getByLabelText('Password'), 'wrong-password');
    await userEvent.click(screen.getByRole('button', { name: 'Log in' }));

    expect((await screen.findByRole('alert')).textContent).toBe('Too many failed logins. Try again in 15 minutes.');
  });
});

describe('the demo banner', () => {
  beforeEach(() => {
    window.location.hash = '';
  });

  it('is shown on a demo server, before and after logging in', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn<typeof fetch>(async (input) => {
        const path = String(input);
        if (path === '/api/demo') return jsonResponse(200, DEMO);
        if (path === '/api/me') return jsonResponse(401, { message: 'Please log in.' });
        return jsonResponse(200, {});
      }),
    );
    render(<App />);

    expect((await screen.findByRole('status')).textContent).toContain('Demo with invented invoices. All visitors share the same data');
    expect(await screen.findByRole('region', { name: 'Demo logins' })).toBeTruthy();
  });
});
