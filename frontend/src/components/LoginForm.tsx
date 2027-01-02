import { type FormEvent, useState } from 'react';
import { api, ApiError } from '../api';
import type { Me } from '../types';

/** What to tell someone whose login did not work. */
export function loginProblem(failure: unknown): string {
  return failure instanceof ApiError ? failure.message : 'The server cannot be reached. Is it running?';
}

export async function logIn(username: string, password: string): Promise<Me> {
  await api.csrf(); // The login itself is CSRF-protected, so the token cookie must exist first.
  return api.login(username, password);
}

export function LoginForm({ onLoggedIn }: { onLoggedIn: (me: Me) => void }) {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      onLoggedIn(await logIn(username, password));
    } catch (failure) {
      setError(loginProblem(failure));
      setPassword('');
    } finally {
      setBusy(false);
    }
  }

  return (
    <form onSubmit={submit} className="login-form" aria-label="Log in">
      <label htmlFor="username">Username</label>
      <input id="username" autoComplete="username" value={username} onChange={(e) => setUsername(e.target.value)} required />
      <label htmlFor="password">Password</label>
      <input
        id="password"
        type="password"
        autoComplete="current-password"
        value={password}
        onChange={(e) => setPassword(e.target.value)}
        required
      />
      {error && <p className="error" role="alert">{error}</p>}
      <button type="submit" disabled={busy}>Log in</button>
    </form>
  );
}
