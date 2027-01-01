import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { App } from './App';
import { dashboard, jsonResponse } from './testData';

const fetchMock = vi.fn<typeof fetch>();

/** Answers like the server: /api/me says who is logged in and the dashboard has no invoices. */
function server(me: { status: number; body?: unknown }) {
  fetchMock.mockImplementation(async (input) => {
    const path = String(input);
    if (path === '/api/csrf') return jsonResponse(200, { headerName: 'X-XSRF-TOKEN' });
    if (path === '/api/me') return jsonResponse(me.status, me.body);
    if (path.startsWith('/api/dashboard')) return jsonResponse(200, dashboard());
    return jsonResponse(200, []);
  });
}

beforeEach(() => {
  vi.stubGlobal('fetch', fetchMock);
  window.location.hash = '';
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
});

describe('App', () => {
  it('shows the login page when nobody is logged in', async () => {
    server({ status: 401, body: { message: 'Please log in.' } });
    render(<App />);
    expect(await screen.findByRole('button', { name: 'Log in' })).toBeTruthy();
  });

  it('shows only the menu entries the roles allow', async () => {
    server({ status: 200, body: { username: 'anna', roles: ['UPLOADER'], companyName: 'Example Company' } });
    render(<App />);

    const nav = await screen.findByRole('navigation', { name: 'Main' });
    expect(nav.textContent).toContain('Dashboard');
    expect(nav.textContent).toContain('Invoices');
    expect(nav.textContent).toContain('Upload');
    expect(nav.textContent).toContain('Problems');
    expect(nav.textContent).not.toContain('Waiting for approval');
    expect(nav.textContent).not.toContain('Users');
  });

  it('offers to change the password, but not to the demo users', async () => {
    const answers = (username: string) =>
      fetchMock.mockImplementation(async (input) => {
        const path = String(input);
        if (path === '/api/demo') return jsonResponse(200, { demo: true, users: { 'demo-uploader': 'creates' } });
        if (path === '/api/me') return jsonResponse(200, { username, roles: ['UPLOADER'], companyName: 'Example Company' });
        if (path.startsWith('/api/dashboard')) return jsonResponse(200, dashboard());
        return jsonResponse(200, []);
      });
    answers('anna');
    render(<App />);
    expect((await screen.findByRole('link', { name: 'Change password' })).getAttribute('href')).toBe('#/password');
    cleanup();

    answers('demo-uploader');
    render(<App />);
    await screen.findAllByText('demo-uploader');
    expect(screen.queryByRole('link', { name: 'Change password' })).toBeNull();
  });

  it('explains a missing role instead of showing the admin page', async () => {
    server({ status: 200, body: { username: 'anna', roles: ['UPLOADER'], companyName: 'Example Company' } });
    window.location.hash = '#/admin';
    render(<App />);
    expect(await screen.findByText('This page needs the ADMIN role. Ask an admin if you need it.')).toBeTruthy();
  });

  it('logs in and shows the invoices', async () => {
    let loggedIn = false;
    fetchMock.mockImplementation(async (input, init) => {
      const path = String(input);
      if (path === '/api/login' && init?.method === 'POST') {
        loggedIn = true;
        return jsonResponse(200, { username: 'ben', roles: ['APPROVER'], companyName: 'Example Company' });
      }
      if (path === '/api/me') {
        return loggedIn
          ? jsonResponse(200, { username: 'ben', roles: ['APPROVER'], companyName: 'Example Company' })
          : jsonResponse(401, {});
      }
      if (path.startsWith('/api/dashboard')) return jsonResponse(200, dashboard());
      return jsonResponse(200, []);
    });
    render(<App />);

    await userEvent.type(await screen.findByLabelText('Username'), 'ben');
    await userEvent.type(screen.getByLabelText('Password'), 'ben-long-password');
    await userEvent.click(screen.getByRole('button', { name: 'Log in' }));

    expect(await screen.findByRole('heading', { name: 'Dashboard' })).toBeTruthy();
    expect(screen.getByText('No invoices yet')).toBeTruthy();
  });

  it('opens the invoices after login when the address is a page the user may not open', async () => {
    fetchMock.mockImplementation(async (input) => {
      const path = String(input);
      if (path === '/api/login') return jsonResponse(200, { username: 'anna', roles: ['UPLOADER'], companyName: 'Example Company' });
      if (path === '/api/me') return jsonResponse(401, {});
      if (path.startsWith('/api/dashboard')) return jsonResponse(200, dashboard());
      return jsonResponse(200, []);
    });
    window.location.hash = '#/admin'; // Left over from an admin who logged out.
    render(<App />);

    await userEvent.type(await screen.findByLabelText('Username'), 'anna');
    await userEvent.type(screen.getByLabelText('Password'), 'anna-long-password');
    await userEvent.click(screen.getByRole('button', { name: 'Log in' }));

    expect(await screen.findByRole('heading', { name: 'Dashboard' })).toBeTruthy();
    expect(window.location.hash).toBe('#/dashboard');
  });

  it('shows the real pending count for approvers and offers a menu on mobile', async () => {
    server({
      status: 200,
      body: { username: 'ben', roles: ['APPROVER'], companyName: 'Example Company' },
    });
    fetchMock.mockImplementation(async (input) => {
      const path = String(input);
      if (path === '/api/csrf') return jsonResponse(200, {});
      if (path === '/api/me') {
        return jsonResponse(200, { username: 'ben', roles: ['APPROVER'], companyName: 'Example Company' });
      }
      if (path.startsWith('/api/dashboard')) {
        return jsonResponse(200, dashboard({ waitingForApproval: 27 }));
      }
      return jsonResponse(200, []);
    });
    render(<App />);

    const waiting = await screen.findByRole('link', { name: /Waiting for approval/ });
    expect(waiting.textContent).toContain('27');
    expect(screen.queryByRole('link', { name: 'Upload' })).toBeNull();

    const menu = screen.getByRole('button', { name: 'Menu' });
    await userEvent.click(menu);
    expect(menu.getAttribute('aria-expanded')).toBe('true');
    await userEvent.click(screen.getByRole('button', { name: 'Close navigation menu' }));
    expect(menu.getAttribute('aria-expanded')).toBe('false');
  });
});
