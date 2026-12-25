import { type FormEvent, useCallback, useEffect, useState } from 'react';
import { api, ApiError } from '../api';
import { dateTime, text } from '../format';
import { links } from '../router';
import { ALL_ROLES, type AuditEvent, type Me, type Role, type UserSummary } from '../types';

export function AdminPage({ me }: { me: Me }) {
  const [users, setUsers] = useState<UserSummary[]>([]);
  const [events, setEvents] = useState<AuditEvent[]>([]);
  const [error, setError] = useState<string | null>(null);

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
        <div className="table-scroll">
          <table>
            <thead>
              <tr>
                <th>Username</th>
                <th>Roles</th>
                <th>Status</th>
                <th>Created</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {users.map((user) => (
                <tr key={user.username}>
                  <td>{user.username}</td>
                  <td>{user.roles.join(', ')}</td>
                  <td>{user.enabled ? 'Active' : 'Disabled'}</td>
                  <td>{dateTime(user.createdAt)}</td>
                  <td>
                    {user.enabled && user.username !== me.username && (
                      <button type="button" className="small" onClick={() => disable(user.username)}>
                        Disable
                      </button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <CreateUserForm onCreated={load} />
      </section>

      <section className="panel" aria-label="Audit log">
        <h2>Audit log</h2>
        <p className="hint">The newest 100 events. Nothing here can be changed or deleted.</p>
        <div className="table-scroll">
          <table>
            <thead>
              <tr>
                <th>When</th>
                <th>Who</th>
                <th>What</th>
                <th>Details</th>
              </tr>
            </thead>
            <tbody>
              {events.map((event) => (
                <tr key={event.id}>
                  <td>{dateTime(event.occurredAt)}</td>
                  <td>{event.actor}</td>
                  <td>{event.action}</td>
                  <td>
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
        </div>
      </section>
    </>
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
