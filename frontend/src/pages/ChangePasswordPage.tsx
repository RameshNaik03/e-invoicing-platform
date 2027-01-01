import { type FormEvent, useState } from 'react';
import { api, ApiError } from '../api';
import type { Me } from '../types';

/** Every user changes their own password here. The server checks the current one again. */
export function ChangePasswordPage({ me }: { me: Me }) {
  const [current, setCurrent] = useState('');
  const [password, setPassword] = useState('');
  const [repeated, setRepeated] = useState('');
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState<{ error: boolean; text: string } | null>(null);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (password !== repeated) {
      setMessage({ error: true, text: 'The two new passwords are not the same.' });
      return;
    }
    setBusy(true);
    setMessage(null);
    try {
      await api.changePassword(current, password);
      setCurrent('');
      setPassword('');
      setRepeated('');
      setMessage({ error: false, text: 'Your password is changed. Use the new one from now on.' });
    } catch (e) {
      setMessage({ error: true, text: e instanceof ApiError ? e.message : 'Could not change the password.' });
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <h1>Change password</h1>
      <section className="panel">
        <form onSubmit={submit} className="own-password" aria-label="Change password">
          <p className="hint">You stay logged in here. Everywhere else, {me.username} is logged out.</p>
          {/* Tells password managers which account this is. */}
          <input type="text" autoComplete="username" value={me.username} readOnly hidden />
          <label htmlFor="current-password">Current password</label>
          <input
            id="current-password"
            type="password"
            autoComplete="current-password"
            value={current}
            onChange={(e) => setCurrent(e.target.value)}
            required
          />
          <label htmlFor="new-password">New password (at least 12 characters)</label>
          <input
            id="new-password"
            type="password"
            autoComplete="new-password"
            minLength={12}
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            required
          />
          <label htmlFor="new-password-repeated">Repeat the new password</label>
          <input
            id="new-password-repeated"
            type="password"
            autoComplete="new-password"
            value={repeated}
            onChange={(e) => setRepeated(e.target.value)}
            required
          />
          {message && (
            <p className={message.error ? 'error' : 'success'} role={message.error ? 'alert' : 'status'}>
              {message.text}
            </p>
          )}
          <button type="submit" disabled={busy}>
            {busy ? 'Changing…' : 'Change password'}
          </button>
        </form>
      </section>
    </>
  );
}
