import { type ReactNode, useCallback, useEffect, useRef, useState } from 'react';
import { api, ApiError, onUnauthorized } from './api';
import { AdminPage } from './pages/AdminPage';
import { AuditHistoryPage } from './pages/AuditHistoryPage';
import { ChangePasswordPage } from './pages/ChangePasswordPage';
import { DraftPage } from './pages/DraftPage';
import { InvoiceDetailPage } from './pages/InvoiceDetailPage';
import { InvoiceListPage } from './pages/InvoiceListPage';
import { LandingPage } from './pages/LandingPage';
import { OverviewPage } from './pages/OverviewPage';
import { SampleInvoicePage } from './pages/SampleInvoicePage';
import { UploadPage } from './pages/UploadPage';
import { links, navigate, type Route, useRoute } from './router';
import type { DashboardData, DemoInfo, Me, Role } from './types';

export function App() {
  const [me, setMe] = useState<Me | null | undefined>(undefined);
  const [aiEnabled, setAiEnabled] = useState(false);
  const [demo, setDemo] = useState<DemoInfo | null | undefined>(undefined);
  const [waitingCount, setWaitingCount] = useState<number | null>(null);
  const [countError, setCountError] = useState<string | null>(null);
  const main = useRef<HTMLElement>(null);
  const shownRoute = useRef<Route | null>(null);
  /** Only the newest answer may set the waiting number: an older one may have been counted before a decision. */
  const countRequest = useRef(0);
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
    countRequest.current++;
    setWaitingCount(data.waitingForYou);
    setCountError(null);
  }, []);

  const refreshCount = useCallback(() => {
    const request = ++countRequest.current;
    api.dashboard(30).then(
      (data) => {
        if (request === countRequest.current) {
          setWaitingCount(data.waitingForYou);
          setCountError(null);
        }
      },
      (failure) => {
        if (request === countRequest.current) {
          setCountError(failure instanceof ApiError ? failure.message : 'Could not load the number of waiting invoices.');
        }
      },
    );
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
      countRequest.current++;
      setWaitingCount(null);
      setCountError(null);
      return;
    }
    // The overview loads the same data for itself, and only approvers see the number.
    if (route.page !== 'dashboard' && me.roles.includes('APPROVER')) {
      refreshCount();
    }
  }, [me, route, refreshCount]);

  // A new page starts at its top, for the eyes and for the keyboard.
  useEffect(() => {
    setMenuOpen(false);
    if (shownRoute.current !== null && shownRoute.current !== route) {
      document.documentElement.scrollTop = 0;
      main.current?.focus({ preventScroll: true });
    }
    shownRoute.current = route;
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
        <LandingPage onLoggedIn={loggedIn} demo={demo} />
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
  const on = (...pages: Route['page'][]) => pages.includes(route.page);
  return (
    <>
      <button type="button" className="skip" onClick={() => main.current?.focus()}>Skip to content</button>
      {demo && <DemoBanner />}
      <header className="topbar" onKeyDown={(event) => event.key === 'Escape' && setMenuOpen(false)}>
        <div className="topbar-row">
          <a className="brand" href={links.dashboard}>E-invoicing platform</a>
          <button
            type="button"
            className="secondary menu-toggle"
            aria-controls="main-menu"
            aria-expanded={menuOpen}
            onClick={() => setMenuOpen((open) => !open)}
          >
            Menu
          </button>
          <span className="who">{me.username}, {me.companyName}</span>
        </div>
        <div id="main-menu" className={menuOpen ? 'menu menu-open' : 'menu'}>
          <nav aria-label="Main">
            <NavLink href={links.dashboard} current={on('dashboard')}>Overview</NavLink>
            {has('APPROVER') && (
              <NavLink href={links.waiting} current={on('waiting')}>
                Waiting
                <span className="nav-count" aria-label={`${waitingCount ?? 'Loading'} waiting for your decision`}>
                  {waitingCount === null ? '–' : new Intl.NumberFormat('de-DE').format(waitingCount)}
                </span>
              </NavLink>
            )}
            <NavLink href={links.problems} current={on('problems')}>Problems</NavLink>
            <NavLink href={links.invoices} current={on('invoices', 'invoice')}>Invoices</NavLink>
            {has('UPLOADER') && (
              <NavLink href={links.upload} current={on('upload', 'draft')}>{demo ? 'Add a sample' : 'Add an invoice'}</NavLink>
            )}
            {has('ADMIN') && (
              <>
                <NavLink href={links.audit} current={on('audit')}>Audit history</NavLink>
                <NavLink href={links.users} current={on('users')}>Users</NavLink>
              </>
            )}
          </nav>
          <div className="account">
            {ownPassword && <NavLink href={links.password} current={on('password')}>Change password</NavLink>}
            <button type="button" className="link" onClick={logout}>Log out</button>
          </div>
        </div>
      </header>
      <main className="page" ref={main} tabIndex={-1}>
        {countError && !on('dashboard') && <p className="error" role="alert">{countError}</p>}
        <Page
          me={me}
          route={route}
          aiEnabled={aiEnabled}
          demo={demo}
          onDashboardLoaded={dashboardLoaded}
          onDecided={refreshCount}
        />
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
  onDecided: () => void;
}

function Page({ me, route, aiEnabled, demo, onDashboardLoaded, onDecided }: PageProps) {
  const role = requiredRole(route);
  if (role && !me.roles.includes(role)) {
    return <NotAllowed role={role} />;
  }
  switch (route.page) {
    case 'dashboard':
      return <OverviewPage me={me} demo={demo} aiEnabled={aiEnabled} onDashboardLoaded={onDashboardLoaded} />;
    case 'invoices':
      return <InvoiceListPage key="invoices" />;
    case 'waiting':
      return <InvoiceListPage key="waiting" view="waiting" />;
    case 'problems':
      return <InvoiceListPage key="problems" view="problems" />;
    case 'invoice':
      return (
        <InvoiceDetailPage
          key={route.id}
          me={me}
          id={route.id}
          aiEnabled={aiEnabled}
          demo={demo}
          onDecided={onDecided}
        />
      );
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
          This page does not exist. <a href={links.dashboard}>Go to the overview</a>.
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
