import { type FormEvent, useState } from 'react';
import { api, ApiError } from '../api';
import type { DemoInfo, Me } from '../types';

export function LoginPage({ onLoggedIn, demo = null }: { onLoggedIn: (me: Me) => void; demo?: DemoInfo | null }) {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await api.csrf(); // The login itself is CSRF-protected, so the token cookie must exist first.
      onLoggedIn(await api.login(username, password));
    } catch (failure) {
      setError(failure instanceof ApiError ? failure.message : 'The server cannot be reached. Is it running?');
      setPassword('');
    } finally {
      setBusy(false);
    }
  }

  return (
    <main className="login">
      <h1>E-invoicing</h1>
      <form onSubmit={submit} className="panel">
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
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
        <button type="submit" disabled={busy}>
          Log in
        </button>
      </form>
      {demo?.users && demo.password && (
        <section className="panel" aria-label="Demo logins">
          <h2>Try it</h2>
          <p className="hint">
            Create a sample invoice as one user, then approve it as the other: nobody may approve their own. The password
            for both is <code>{demo.password}</code>.
          </p>
          <ul className="demo-users">
            {Object.entries(demo.users).map(([name, does]) => (
              <li key={name}>
                <button
                  type="button"
                  className="small"
                  onClick={() => {
                    setUsername(name);
                    setPassword(demo.password ?? '');
                  }}
                >
                  Use {name}
                </button>{' '}
                {does}
              </li>
            ))}
          </ul>
        </section>
      )}
    </main>
  );
}
