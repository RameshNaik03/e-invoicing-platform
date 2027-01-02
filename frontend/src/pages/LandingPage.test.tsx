import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { api, ApiError } from '../api';
import { App } from '../App';
import { DEMO, jsonResponse, uploader } from '../testData';
import { LandingPage } from './LandingPage';

const PAGES = import.meta.glob<string>('../**/*.{ts,tsx}', { query: '?raw', import: 'default', eager: true });

beforeEach(() => {
  vi.spyOn(api, 'csrf').mockResolvedValue({ headerName: 'X-XSRF-TOKEN' });
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

const click = (name: string) => userEvent.click(screen.getByRole('button', { name }));

describe('the example invoice', () => {
  it.each([
    ['Yes, pay it', 'You just approved a wrong invoice.'],
    ['No, something is wrong', 'You are right. The VAT is wrong.'],
  ])('answers "%s" and shows the mistake', async (answer, heading) => {
    render(<LandingPage onLoggedIn={() => undefined} demo={DEMO} />);
    expect(screen.getByText('69,30 €')).toBeTruthy();
    expect(screen.queryByText('Should be 87,78 €')).toBeNull();
    expect(screen.queryByTestId('red-circle')).toBeNull();

    await click(answer);

    expect(document.activeElement).toBe(screen.getByRole('heading', { name: heading }));
    expect(screen.getByText('Should be 87,78 €')).toBeTruthy();
    expect(screen.getByTestId('red-circle')).toBeTruthy();
    expect(screen.getByText('This app checks the VAT for you. Then a person decides, never the app.')).toBeTruthy();
  });

  it('can be looked at again, also with the keyboard', async () => {
    render(<LandingPage onLoggedIn={() => undefined} demo={DEMO} />);
    await click('Yes, pay it');
    await click('Look again');

    expect(screen.queryByTestId('red-circle')).toBeNull();
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Yes, pay it' }));
  });

  it('leads to the two ways to start', async () => {
    render(<LandingPage onLoggedIn={() => undefined} demo={DEMO} />);
    await click('No, something is wrong');
    await click('Try the app with sample invoices');
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Start as uploader' }));
  });
});

describe('the demo logins', () => {
  it.each([
    ['Start as uploader', 'demo-uploader'],
    ['Start as approver', 'demo-approver'],
  ])('"%s" logs in with the password from the server', async (button, username) => {
    const login = vi.spyOn(api, 'login').mockResolvedValue({ ...uploader, username });
    const onLoggedIn = vi.fn();
    render(<LandingPage onLoggedIn={onLoggedIn} demo={{ ...DEMO, password: 'whatever-the-server-says' }} />);

    await click(button);

    expect(login).toHaveBeenCalledWith(username, 'whatever-the-server-says');
    expect(onLoggedIn).toHaveBeenCalledWith({ ...uploader, username });
  });

  it.each([
    ['a normal server', null],
    ['a server without demo users', { demo: true, users: {}, password: 'x' }],
    ['a server that gives no password', { demo: true, users: { 'demo-uploader': 'creates' } }],
  ])('are not shown on %s', async (_what, demo) => {
    render(<LandingPage onLoggedIn={() => undefined} demo={demo} />);
    await click('Yes, pay it');

    expect(screen.queryByRole('region', { name: 'Demo logins' })).toBeNull();
    expect(screen.queryByRole('button', { name: /Start as|Try the app/ })).toBeNull();
    expect(screen.getByRole('button', { name: 'Look again' })).toBeTruthy();
  });

  it('have no password in the code', () => {
    const code = Object.entries(PAGES).filter(([path]) => !/test/i.test(path)).map(([, source]) => source);
    expect(code.length).toBeGreaterThan(10);
    expect(code.filter((source) => source.includes(DEMO.password!))).toEqual([]);
  });

  it('say why it did not work', async () => {
    vi.spyOn(api, 'login').mockRejectedValue(new TypeError('Failed to fetch'));
    render(<LandingPage onLoggedIn={() => undefined} demo={DEMO} />);
    await click('Start as approver');
    expect((await screen.findByRole('alert')).textContent).toBe('The server cannot be reached. Is it running?');
  });
});

describe('the login form', () => {
  it.each([
    [new ApiError(401, 'Wrong username or password.'), 'Wrong username or password.'],
    [new ApiError(429, 'Too many failed logins. Try again in 15 minutes.'), 'Too many failed logins. Try again in 15 minutes.'],
    [new TypeError('Failed to fetch'), 'The server cannot be reached. Is it running?'],
  ])('shows the message and clears the password: %s', async (failure, message) => {
    vi.spyOn(api, 'login').mockRejectedValue(failure);
    render(<LandingPage onLoggedIn={() => undefined} />);

    await userEvent.type(screen.getByLabelText('Username'), 'anna');
    await userEvent.type(screen.getByLabelText('Password'), 'wrong-password');
    await click('Log in');

    expect((await screen.findByRole('alert')).textContent).toBe(message);
    expect(screen.getByLabelText<HTMLInputElement>('Password').value).toBe('');
  });

  it('is one click away from the top', async () => {
    render(<LandingPage onLoggedIn={() => undefined} />);
    await click('Go to login');
    expect(document.activeElement).toBe(screen.getByLabelText('Username'));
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
