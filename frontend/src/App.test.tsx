import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { App } from './App';
import { approver, dashboard, invoice, jsonResponse } from './testData';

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
  it('shows the landing page with the login when nobody is logged in', async () => {
    server({ status: 401, body: { message: 'Please log in.' } });
    render(<App />);
    expect(await screen.findByRole('button', { name: 'Log in' })).toBeTruthy();
  });

  it('shows only the menu entries the roles allow', async () => {
    server({ status: 200, body: { username: 'anna', roles: ['UPLOADER'], companyName: 'Example Company' } });
    render(<App />);

    const nav = await screen.findByRole('navigation', { name: 'Main' });
    expect(nav.textContent).toContain('Overview');
    expect(nav.textContent).toContain('Invoices');
    expect(nav.textContent).toContain('Add an invoice');
    expect(nav.textContent).toContain('Problems');
    expect(nav.textContent).not.toContain('Waiting');
    expect(nav.textContent).not.toContain('Users');
    expect(nav.textContent).not.toContain('Audit history');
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
    await screen.findByText('demo-uploader, Example Company');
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

    expect(await screen.findByRole('heading', { name: 'No invoices wait for your decision' })).toBeTruthy();
    expect(screen.getByText('New invoices appear here after an uploader adds them.')).toBeTruthy();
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

    expect(await screen.findByRole('heading', { name: 'No invoices wait for an approver' })).toBeTruthy();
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
        return jsonResponse(200, dashboard({ waitingForApproval: 30, waitingForYou: 27 }));
      }
      return jsonResponse(200, []);
    });
    render(<App />);

    const waiting = await screen.findByRole('link', { name: /^Waiting/ });
    expect(waiting.textContent).toContain('27');
    expect(screen.queryByRole('link', { name: 'Add an invoice' })).toBeNull();

    const menu = screen.getByRole('button', { name: 'Menu' });
    await userEvent.click(menu);
    expect(menu.getAttribute('aria-expanded')).toBe('true');
    await userEvent.keyboard('{Escape}');
    expect(menu.getAttribute('aria-expanded')).toBe('false');
  });

  describe('the waiting number', () => {
    const ID = '11111111-2222-3333-4444-555555555555';
    const count = async () => (await screen.findByRole('link', { name: /^Waiting/ })).textContent;

    it('falls right after a decision, without leaving the page', async () => {
      let decided = false;
      fetchMock.mockImplementation(async (input, init) => {
        const path = String(input);
        if (path === '/api/me') return jsonResponse(200, approver);
        if (path.startsWith('/api/dashboard')) return jsonResponse(200, dashboard({ waitingForYou: decided ? 4 : 5 }));
        if (path.endsWith('/approve') && init?.method === 'POST') decided = true;
        if (path.startsWith(`/api/invoices/${ID}`) && !path.endsWith('/history')) {
          return jsonResponse(200, invoice(decided ? { status: 'APPROVED', decidedBy: 'ben' } : {}));
        }
        return jsonResponse(200, []);
      });
      window.location.hash = `#/invoices/${ID}`;
      render(<App />);

      await userEvent.click(await screen.findByRole('radio', { name: 'Approve' }));
      await waitFor(async () => expect(await count()).toBe('Waiting5'));
      await userEvent.click(screen.getByRole('button', { name: 'Approve invoice' }));

      await waitFor(async () => expect(await count()).toBe('Waiting4'));
      expect(window.location.hash).toBe(`#/invoices/${ID}`);
    });

    it('ignores an older answer that arrives late', async () => {
      const answers: ((response: Response) => void)[] = [];
      fetchMock.mockImplementation(async (input) => {
        const path = String(input);
        if (path === '/api/me') return jsonResponse(200, approver);
        if (path.startsWith('/api/dashboard')) return new Promise<Response>((resolve) => answers.push(resolve));
        return jsonResponse(200, []);
      });
      window.location.hash = '#/problems';
      render(<App />);
      await screen.findByRole('heading', { name: 'Problems' });
      window.location.hash = '#/invoices';
      await screen.findByRole('heading', { name: 'Invoices' });
      expect(answers.length).toBeGreaterThan(1);

      answers.pop()!(jsonResponse(200, dashboard({ waitingForYou: 4 })));
      await waitFor(async () => expect(await count()).toBe('Waiting4'));
      answers.forEach((answer) => answer(jsonResponse(200, dashboard({ waitingForYou: 5 }))));
      await new Promise((resolve) => setTimeout(resolve, 20));

      expect(await count()).toBe('Waiting4');
    });
  });
});
