import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api, ApiError } from '../api';
import type { Me } from '../types';
import { ChangePasswordPage } from './ChangePasswordPage';

const ANNA: Me = { username: 'anna', roles: ['UPLOADER'], companyName: 'Example Company' };

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

async function fill(current: string, password: string, repeated: string) {
  render(<ChangePasswordPage me={ANNA} />);
  await userEvent.type(screen.getByLabelText('Current password'), current);
  await userEvent.type(screen.getByLabelText('New password (at least 12 characters)'), password);
  await userEvent.type(screen.getByLabelText('Repeat the new password'), repeated);
  await userEvent.click(screen.getByRole('button', { name: 'Change password' }));
}

describe('changing the own password', () => {
  it('sends both passwords and empties the form', async () => {
    const change = vi.spyOn(api, 'changePassword').mockResolvedValue(ANNA);
    await fill('the-old-password', 'a-new-long-password', 'a-new-long-password');
    expect(change).toHaveBeenCalledWith('the-old-password', 'a-new-long-password');
    expect((await screen.findByRole('status')).textContent).toBe('Your password is changed. Use the new one from now on.');
    expect((screen.getByLabelText('Current password') as HTMLInputElement).value).toBe('');
  });

  it('sends nothing when the new passwords differ', async () => {
    const change = vi.spyOn(api, 'changePassword').mockResolvedValue(ANNA);
    await fill('the-old-password', 'a-new-long-password', 'a-new-long-passwort');
    expect(screen.getByRole('alert').textContent).toBe('The two new passwords are not the same.');
    expect(change).not.toHaveBeenCalled();
  });

  it('shows why the server refused', async () => {
    vi.spyOn(api, 'changePassword').mockRejectedValue(new ApiError(400, 'The current password is wrong.'));
    await fill('not-the-password', 'a-new-long-password', 'a-new-long-password');
    expect((await screen.findByRole('alert')).textContent).toBe('The current password is wrong.');
  });
});
