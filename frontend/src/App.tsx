import { type ReactNode, useEffect, useState } from 'react';
import { api, onUnauthorized } from './api';
import { AdminPage } from './pages/AdminPage';
import { ChangePasswordPage } from './pages/ChangePasswordPage';
import { DraftPage } from './pages/DraftPage';
import { InvoiceDetailPage } from './pages/InvoiceDetailPage';
import { InvoiceListPage } from './pages/InvoiceListPage';
import { LoginPage } from './pages/LoginPage';
import { SampleInvoicePage } from './pages/SampleInvoicePage';
import { UploadPage } from './pages/UploadPage';
import { links, navigate, type Route, useRoute } from './router';
import type { DemoInfo, Me, Role } from './types';

export function App() {
  // undefined = still asking the server, null = not logged in.
  const [me, setMe] = useState<Me | null | undefined>(undefined);
  const [aiEnabled, setAiEnabled] = useState(false);
  // undefined = still asking the server, null = not a demo.
  const [demo, setDemo] = useState<DemoInfo | null | undefined>(undefined);
  const route = useRoute();

  useEffect(() => {
    api.demo().then(
      (info) => setDemo(info?.demo === true ? info : null),
      () => setDemo(null),
    );
  }, []);

  useEffect(() => {
    if (!me) {
      return;
    }
    api.settings().then(
      (settings) => setAiEnabled(settings.aiEnabled === true),
      () => setAiEnabled(false),
    );
  }, [me]);

  useEffect(() => {
    onUnauthorized(() => setMe(null)); // For example when the 30-minute session ran out.
    api
      .csrf()
      .catch(() => undefined)
      .then(() => api.me())
      .then(setMe, () => setMe(null));
  }, []);

  function loggedIn(user: Me) {
    // The address may still be a page of the previous user that this one may not open.
    const role = requiredRole(route);
    if (role && !user.roles.includes(role)) {
      navigate(links.invoices);
    }
    setMe(user);
  }

  if (me === undefined || demo === undefined) {
    return <p className="center">Loading…</p>;
  }
  if (me === null) {
    return (
      <>
        {demo && <DemoBanner />}
        <LoginPage onLoggedIn={loggedIn} demo={demo} />
      </>
    );
  }

  async function logout() {
    try {
      await api.logout();
    } finally {
      setMe(null);
    }
  }

  const has = (role: Role) => me.roles.includes(role);
  // The demo users share one published password, which the server never changes.
  const ownPassword = !Object.keys(demo?.users ?? {}).includes(me.username);
  return (
    <>
      {demo && <DemoBanner />}
      <header className="top">
        <a className="brand" href={links.invoices}>
          E-invoicing platform
        </a>
        {/* On a phone, a menu with only "Invoices" is left out: the name of the app leads there too. */}
        <nav aria-label="Main" className={has('UPLOADER') || has('ADMIN') || ownPassword ? undefined : 'single'}>
          <NavLink href={links.invoices} current={route.page === 'invoices' || route.page === 'invoice'}>
            Invoices
          </NavLink>
          {has('UPLOADER') && (
            <NavLink href={links.upload} current={route.page === 'upload' || route.page === 'draft'}>
              {demo ? 'Sample invoices' : 'Upload'}
            </NavLink>
          )}
          {has('ADMIN') && (
            <NavLink href={links.admin} current={route.page === 'admin'}>
              Admin
            </NavLink>
          )}
          {ownPassword && (
            <NavLink href={links.password} current={route.page === 'password'}>
              Change password
            </NavLink>
          )}
        </nav>
        <div className="who">
          <span className="username">{me.username}</span>
          <button type="button" className="plain" onClick={logout}>
            Log out
          </button>
        </div>
      </header>
      <main>
        <Page me={me} route={route} aiEnabled={aiEnabled} demo={demo} />
      </main>
    </>
  );
}

function NavLink({ href, current, children }: { href: string; current: boolean; children: ReactNode }) {
  return (
    <a href={href} aria-current={current ? 'page' : undefined}>
      {children}
    </a>
  );
}

/** The role a page needs, or null if every user may open it. */
function requiredRole(route: Route): Role | null {
  switch (route.page) {
    case 'upload':
    case 'draft':
      return 'UPLOADER';
    case 'admin':
      return 'ADMIN';
    default:
      return null;
  }
}

interface PageProps {
  me: Me;
  route: Route;
  aiEnabled: boolean;
  demo: DemoInfo | null;
}

function Page({ me, route, aiEnabled, demo }: PageProps) {
  // This check only hides what the user cannot use. The server enforces the roles on every request.
  const role = requiredRole(route);
  if (role && !me.roles.includes(role)) {
    return <NotAllowed role={role} />;
  }
  switch (route.page) {
    case 'invoices':
      return <InvoiceListPage />;
    case 'invoice':
      return <InvoiceDetailPage key={route.id} me={me} id={route.id} aiEnabled={aiEnabled} demo={demo} />;
    case 'upload':
      return demo ? <SampleInvoicePage /> : <UploadPage aiEnabled={aiEnabled} />;
    case 'draft':
      return <DraftPage key={route.id} me={me} id={route.id} />;
    case 'admin':
      return <AdminPage me={me} />;
    case 'password':
      return <ChangePasswordPage me={me} />;
    case 'not-found':
      return (
        <p>
          This page does not exist. <a href={links.invoices}>Go to the invoices</a>.
        </p>
      );
  }
}

function DemoBanner() {
  return (
    <div className="demo-banner" role="status">
      Demo with invented invoices. All visitors share the same data, and it may be deleted.
    </div>
  );
}

function NotAllowed({ role }: { role: Role }) {
  return <p className="note">This page needs the {role} role. Ask an admin if you need it.</p>;
}
