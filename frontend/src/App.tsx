import { type ReactNode, useCallback, useEffect, useState } from 'react';
import { api, ApiError, onUnauthorized } from './api';
import { AdminPage } from './pages/AdminPage';
import { AuditHistoryPage } from './pages/AuditHistoryPage';
import { ChangePasswordPage } from './pages/ChangePasswordPage';
import { DashboardPage } from './pages/DashboardPage';
import { DraftPage } from './pages/DraftPage';
import { InvoiceDetailPage } from './pages/InvoiceDetailPage';
import { InvoiceListPage } from './pages/InvoiceListPage';
import { LoginPage } from './pages/LoginPage';
import { SampleInvoicePage } from './pages/SampleInvoicePage';
import { UploadPage } from './pages/UploadPage';
import { links, navigate, type Route, useRoute } from './router';
import type { DashboardData, DemoInfo, Me, Role } from './types';

export function App() {
  const [me, setMe] = useState<Me | null | undefined>(undefined);
  const [aiEnabled, setAiEnabled] = useState(false);
  const [demo, setDemo] = useState<DemoInfo | null | undefined>(undefined);
  const [waitingCount, setWaitingCount] = useState<number | null>(null);
  const [dashboardCountError, setDashboardCountError] = useState<string | null>(null);
  const [menuOpen, setMenuOpen] = useState(false);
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

  const dashboardLoaded = useCallback((data: DashboardData) => {
    setWaitingCount(data.waitingForApproval);
    setDashboardCountError(null);
  }, []);

  useEffect(() => {
    onUnauthorized(() => setMe(null));
    api
      .csrf()
      .catch(() => undefined)
      .then(() => api.me())
      .then(setMe, () => setMe(null));
  }, []);

  useEffect(() => {
    if (!me) {
      setWaitingCount(null);
      setDashboardCountError(null);
      return;
    }
    if (route.page === 'dashboard') {
      return;
    }
    let active = true;
    setDashboardCountError(null);
    api.dashboard(7).then(
      dashboardLoaded,
      (failure) => {
        if (active) {
          setDashboardCountError(
            failure instanceof ApiError ? failure.message : 'Could not load the waiting-for-approval count.',
          );
        }
      },
    );
    return () => {
      active = false;
    };
  }, [me, route, dashboardLoaded]);

  useEffect(() => {
    setMenuOpen(false);
  }, [route]);

  function loggedIn(user: Me) {
    const role = requiredRole(route);
    if (role && !user.roles.includes(role)) {
      navigate(links.dashboard);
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
      navigate(links.dashboard);
    }
  }

  const has = (role: Role) => me.roles.includes(role);
  // The demo users share one published password, which the server never changes.
  const ownPassword = !Object.keys(demo?.users ?? {}).includes(me.username);
  return (
    <div className="app-shell">
      <aside id="sidebar" className={`sidebar${menuOpen ? ' sidebar-open' : ''}`}>
        <a className="sidebar-brand" href={links.dashboard}>E-invoicing platform</a>
        <div className="sidebar-company">
          <span>Company</span>
          <strong>{me.companyName}</strong>
        </div>
        <nav id="sidebar-navigation" aria-label="Main">
          <NavLink href={links.dashboard} current={route.page === 'dashboard'} onClick={() => setMenuOpen(false)}>
            Dashboard
          </NavLink>
          <NavLink
            href={links.invoices}
            current={route.page === 'invoices' || route.page === 'invoice'}
            onClick={() => setMenuOpen(false)}
          >
            Invoices
          </NavLink>
          {has('UPLOADER') && (
            <NavLink
              href={links.upload}
              current={route.page === 'upload' || route.page === 'draft'}
              onClick={() => setMenuOpen(false)}
            >
              {demo ? 'Upload samples' : 'Upload'}
            </NavLink>
          )}
          {has('APPROVER') && (
            <NavLink href={links.waiting} current={route.page === 'waiting'} onClick={() => setMenuOpen(false)}>
              Waiting for approval
              <span className="nav-count" aria-label={`${waitingCount ?? 'Loading'} waiting for approval`}>
                {waitingCount === null ? '–' : new Intl.NumberFormat('de-DE').format(waitingCount)}
              </span>
            </NavLink>
          )}
          <NavLink href={links.problems} current={route.page === 'problems'} onClick={() => setMenuOpen(false)}>
            Problems
          </NavLink>
          {has('ADMIN') && (
            <>
              <NavLink href={links.audit} current={route.page === 'audit'} onClick={() => setMenuOpen(false)}>
                Audit history
              </NavLink>
              <NavLink href={links.users} current={route.page === 'users'} onClick={() => setMenuOpen(false)}>
                Users
              </NavLink>
            </>
          )}
          {ownPassword && (
            <NavLink href={links.password} current={route.page === 'password'} onClick={() => setMenuOpen(false)}>
              Change password
            </NavLink>
          )}
        </nav>
        <div className="sidebar-footer">
          <span>{me.username}</span>
          <button type="button" className="sidebar-logout" onClick={logout}>Log out</button>
        </div>
      </aside>
      {menuOpen && (
        <button
          type="button"
          className="sidebar-scrim"
          aria-label="Close navigation menu"
          onClick={() => setMenuOpen(false)}
        />
      )}
      <div className="main-area">
        {demo && <DemoBanner />}
        <header className="workspace-bar">
          <button
            type="button"
            className="menu-toggle"
            aria-controls="sidebar-navigation"
            aria-expanded={menuOpen}
            onClick={() => setMenuOpen((open) => !open)}
          >
            Menu
          </button>
          <span className="workspace-company">{me.companyName}</span>
          <span className="workspace-user">{me.username}</span>
        </header>
        <main className="page-content">
          {dashboardCountError && route.page !== 'dashboard' && (
            <p className="error" role="alert">{dashboardCountError}</p>
          )}
          <Page me={me} route={route} aiEnabled={aiEnabled} demo={demo} onDashboardLoaded={dashboardLoaded} />
        </main>
      </div>
    </div>
  );
}

function NavLink({
  href,
  current,
  children,
  onClick,
}: {
  href: string;
  current: boolean;
  children: ReactNode;
  onClick: () => void;
}) {
  return (
    <a href={href} aria-current={current ? 'page' : undefined} onClick={onClick}>
      {children}
    </a>
  );
}

function requiredRole(route: Route): Role | null {
  switch (route.page) {
    case 'upload':
    case 'draft':
      return 'UPLOADER';
    case 'waiting':
      return 'APPROVER';
    case 'audit':
    case 'users':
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
  onDashboardLoaded: (data: DashboardData) => void;
}

function Page({ me, route, aiEnabled, demo, onDashboardLoaded }: PageProps) {
  const role = requiredRole(route);
  if (role && !me.roles.includes(role)) {
    return <NotAllowed role={role} />;
  }
  switch (route.page) {
    case 'dashboard':
      return <DashboardPage me={me} demo={demo} onDashboardLoaded={onDashboardLoaded} />;
    case 'invoices':
      return <InvoiceListPage />;
    case 'waiting':
      return <InvoiceListPage view="waiting" />;
    case 'problems':
      return <InvoiceListPage view="problems" />;
    case 'invoice':
      return <InvoiceDetailPage key={route.id} me={me} id={route.id} aiEnabled={aiEnabled} demo={demo} />;
    case 'upload':
      return demo ? <SampleInvoicePage /> : <UploadPage aiEnabled={aiEnabled} />;
    case 'draft':
      return <DraftPage key={route.id} me={me} id={route.id} />;
    case 'users':
      return <AdminPage me={me} />;
    case 'audit':
      return <AuditHistoryPage />;
    case 'password':
      return <ChangePasswordPage me={me} />;
    case 'not-found':
      return (
        <p>
          This page does not exist. <a href={links.dashboard}>Go to the dashboard</a>.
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
