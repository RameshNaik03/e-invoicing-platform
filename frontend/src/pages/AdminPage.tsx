import { type FormEvent, useCallback, useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { dateTime, text } from '../format';
import { links } from '../router';
import { ALL_ROLES, type AuditEvent, type Me, type Role, type UserSummary } from '../types';

export function AdminPage({ me }: { me: Me }) {
  const [users, setUsers] = useState<UserSummary[]>([]);
  const [events, setEvents] = useState<AuditEvent[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [resetting, setResetting] = useState<string | null>(null);

  const load = useCallback(() => {
    Promise.all([api.users(), api.auditEvents()]).then(
      ([loadedUsers, loadedEvents]) => {
        setUsers(loadedUsers);
        setEvents(loadedEvents);
      },
      (e) => setError(e instanceof ApiError ? e.message : 'Could not load the admin data.'),
    );
  }, []);

  useEffect(load, [load]);

  async function disable(username: string) {
    if (!window.confirm(`Disable ${username}? They will no longer be able to log in.`)) {
      return;
    }
    try {
      await api.disableUser(username);
      load();
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Could not disable the user.');
    }
  }

  return (
    <>
      <h1>Admin</h1>
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}

      <section className="panel" aria-label="Users">
        <h2>Users</h2>
        <table className="stack" role="table">
          <thead role="rowgroup">
            <tr role="row">
              <th role="columnheader">Username</th>
              <th role="columnheader">Roles</th>
              <th role="columnheader">Status</th>
              <th role="columnheader">Created</th>
              <th role="columnheader">
                <span className="sr-only">Action</span>
              </th>
            </tr>
          </thead>
          <tbody role="rowgroup">
            {users.map((user) => (
              <tr role="row" key={user.username}>
                <td role="cell" data-label="Username">{user.username}</td>
                <td role="cell" data-label="Roles">{user.roles.join(', ')}</td>
                <td role="cell" data-label="Status">{user.enabled ? 'Active' : 'Disabled'}</td>
                <td role="cell" data-label="Created">{dateTime(user.createdAt)}</td>
                <td role="cell">
                  {user.enabled && user.username !== me.username && (
                    <span className="actions">
                      <button type="button" className="small" onClick={() => setResetting(user.username)}>
                        Reset password
                      </button>
                      <button type="button" className="small" onClick={() => disable(user.username)}>
                        Disable
                      </button>
                    </span>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        {resetting && (
          <ResetPasswordForm key={resetting} username={resetting} onDone={load} onClose={() => setResetting(null)} />
        )}
        <CreateUserForm onCreated={load} />
      </section>

      <section className="panel" aria-label="Audit log">
        <h2>Audit log</h2>
        <p className="hint">The newest 100 events. Nothing here can be changed or deleted.</p>
        <table className="stack" role="table">
          <thead role="rowgroup">
            <tr role="row">
              <th role="columnheader">When</th>
              <th role="columnheader">Who</th>
              <th role="columnheader">What</th>
              <th role="columnheader">Details</th>
            </tr>
          </thead>
          <tbody role="rowgroup">
            {events.map((event) => (
              <tr role="row" key={event.id}>
                <td role="cell" data-label="When">{dateTime(event.occurredAt, { seconds: true })}</td>
                <td role="cell" data-label="Who">{event.actor}</td>
                <td role="cell" data-label="What">{event.action}</td>
                <td role="cell" data-label="Details">
                  {text(event.details)}
                  {event.invoiceId && (
                    <>
                      {' '}
                      <a href={links.invoice(event.invoiceId)}>Open</a>
                    </>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </section>
    </>
  );
}

function ResetPasswordForm({ username, onDone, onClose }: { username: string; onDone: () => void; onClose: () => void }) {
  const [password, setPassword] = useState('');
  const [repeated, setRepeated] = useState('');
  const [message, setMessage] = useState<{ error: boolean; text: string } | null>(null);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (password !== repeated) {
      setMessage({ error: true, text: 'The two passwords are not the same.' });
      return;
    }
    try {
      await api.resetPassword(username, password);
      setMessage({ error: false, text: `${username} can now log in with the new password.` });
      setPassword('');
      setRepeated('');
      onDone();
    } catch (e) {
      setMessage({ error: true, text: e instanceof ApiError ? e.message : 'Could not reset the password.' });
    }
  }

  return (
    <form onSubmit={submit} className="create-user" aria-label={`Reset the password of ${username}`}>
      <h3>Reset the password of {username}</h3>
      <p className="hint">The old password stops working at once and {username} is logged out everywhere.</p>
      <label htmlFor="reset-password">New password (at least 12 characters)</label>
      <input
        id="reset-password"
        type="password"
        autoComplete="new-password"
        minLength={12}
        value={password}
        onChange={(e) => setPassword(e.target.value)}
        autoFocus
        required
      />
      <label htmlFor="reset-password-repeated">Repeat the new password</label>
      <input
        id="reset-password-repeated"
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
      <div className="actions">
        <button type="submit">Set new password</button>
        <button type="button" className="secondary" onClick={onClose}>
          Close
        </button>
      </div>
    </form>
  );
}

function CreateUserForm({ onCreated }: { onCreated: () => void }) {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [roles, setRoles] = useState<Role[]>(['UPLOADER']);
  const [message, setMessage] = useState<{ error: boolean; text: string } | null>(null);

  function toggle(role: Role) {
    setRoles((current) => (current.includes(role) ? current.filter((r) => r !== role) : [...current, role]));
  }

  async function submit(event: FormEvent) {
    event.preventDefault();
    try {
      const created = await api.createUser(username.trim(), password, roles);
      setMessage({ error: false, text: `Created ${created.username}.` });
      setUsername('');
      setPassword('');
      onCreated();
    } catch (e) {
      setMessage({ error: true, text: e instanceof ApiError ? e.message : 'Could not create the user.' });
    }
  }

  return (
    <form onSubmit={submit} className="create-user">
      <h3>New user</h3>
      <label htmlFor="new-username">Username</label>
      <input id="new-username" value={username} onChange={(e) => setUsername(e.target.value)} required />
      <label htmlFor="new-password">Password (at least 12 characters)</label>
      <input
        id="new-password"
        type="password"
        autoComplete="new-password"
        minLength={12}
        value={password}
        onChange={(e) => setPassword(e.target.value)}
        required
      />
      <fieldset>
        <legend>Roles</legend>
        {ALL_ROLES.map((role) => (
          <label key={role} className="inline">
            <input type="checkbox" checked={roles.includes(role)} onChange={() => toggle(role)} /> {role}
          </label>
        ))}
      </fieldset>
      {message && (
        <p className={message.error ? 'error' : 'success'} role={message.error ? 'alert' : 'status'}>
          {message.text}
        </p>
      )}
      <button type="submit">Create user</button>
    </form>
  );
}
