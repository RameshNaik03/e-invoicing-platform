import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { api, ApiError } from '../api';
import type { UserSummary } from '../types';
import { AdminPage } from './AdminPage';

const ANNA: UserSummary = { username: 'anna', roles: ['UPLOADER'], enabled: true, createdAt: '2026-12-01T10:00:00Z' };
const ADMIN: UserSummary = { ...ANNA, username: 'admin', roles: ['ADMIN'] };

beforeEach(() => {
  vi.spyOn(api, 'users').mockResolvedValue([ADMIN, ANNA]);
  vi.spyOn(api, 'auditEvents').mockResolvedValue([]);
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

async function openForm() {
  render(<AdminPage me={{ username: 'admin', roles: ['ADMIN'] }} />);
  await userEvent.click(await screen.findByRole('button', { name: 'Reset password' }));
  return within(screen.getByRole('form', { name: 'Reset the password of anna' }));
}

describe('resetting a password', () => {
  it('sends the new password once both entries are the same', async () => {
    const reset = vi.spyOn(api, 'resetPassword').mockResolvedValue(ANNA);
    const form = await openForm(); // The only such button: not for the own account.

    await userEvent.type(form.getByLabelText('New password (at least 12 characters)'), 'a-new-long-password');
    await userEvent.type(form.getByLabelText('Repeat the new password'), 'a-new-long-passwort');
    await userEvent.click(form.getByRole('button', { name: 'Set new password' }));
    expect(form.getByRole('alert').textContent).toBe('The two passwords are not the same.');
    expect(reset).not.toHaveBeenCalled();

    await userEvent.type(form.getByLabelText('Repeat the new password'), '{Backspace}d');
    await userEvent.click(form.getByRole('button', { name: 'Set new password' }));
    expect(reset).toHaveBeenCalledWith('anna', 'a-new-long-password');
    expect((await form.findByRole('status')).textContent).toBe('anna can now log in with the new password.');
    expect((form.getByLabelText('Repeat the new password') as HTMLInputElement).value).toBe('');
  });

  it('shows why the server refused', async () => {
    vi.spyOn(api, 'resetPassword').mockRejectedValue(new ApiError(404, 'There is no user anna.'));
    const form = await openForm();
    await userEvent.type(form.getByLabelText('New password (at least 12 characters)'), 'a-new-long-password');
    await userEvent.type(form.getByLabelText('Repeat the new password'), 'a-new-long-password');
    await userEvent.click(form.getByRole('button', { name: 'Set new password' }));
    expect((await form.findByRole('alert')).textContent).toBe('There is no user anna.');
  });
});
