import { type FormEvent, useState } from 'react';
import { api, ApiError } from '../api';
import { CHECKS } from '../checks';
import { CheckIcon, CrossIcon } from '../components/Icons';
import { money } from '../format';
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
      <div className="login-half app-half">
        <h1>The app checks.</h1>
        <p className="lead">It reads XRechnung and ZUGFeRD invoices and looks for mistakes before anyone pays.</p>
        <ExampleChecks />
      </div>
      <div className="login-half person-half">
        <h2 className="as-h1">You decide.</h2>
        <p className="lead">Nobody can approve their own invoice, and every decision is recorded.</p>
        <form onSubmit={submit}>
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
          <button type="submit" className="wide" disabled={busy}>
            Log in
          </button>
        </form>
        {demo?.users && demo.password && (
          <section className="demo-logins" aria-label="Demo logins">
            <h3>Try the demo</h3>
            <ul>
              {Object.entries(demo.users).map(([name, does]) => (
                <li key={name}>
                  <div>
                    <div>{name}</div>
                    <div className="hint">{does.charAt(0).toUpperCase() + does.slice(1)}</div>
                  </div>
                  <button
                    type="button"
                    className="link"
                    aria-label={`Use ${name}`}
                    onClick={() => {
                      setUsername(name);
                      setPassword(demo.password ?? '');
                    }}
                  >
                    Use
                  </button>
                </li>
              ))}
            </ul>
            <p className="hint">
              Create a sample invoice as one user, then decide on it as the other. The password for both is{' '}
              <code>{demo.password}</code>.
            </p>
          </section>
        )}
      </div>
    </main>
  );
}

/** A picture of what the app does, made of the real check names. Not the result of a real invoice. */
function ExampleChecks() {
  return (
    <ul className="checks" aria-label="Example of the checks for one invoice">
      {CHECKS.map((check) =>
        check.key === 'vat' ? (
          <li key={check.key}>
            <CrossIcon />
            <strong className="check-name">
              {check.problem}: {money(150, 'EUR')} instead of {money(190, 'EUR')}
            </strong>
          </li>
        ) : (
          <li key={check.key}>
            <CheckIcon />
            <span className="check-name">{check.label}</span>
            <span className="check-result">Passed</span>
          </li>
        ),
      )}
    </ul>
  );
}
