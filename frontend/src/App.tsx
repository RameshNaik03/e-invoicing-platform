import { useEffect, useState } from 'react';
import { api, onUnauthorized } from './api';
import { AdminPage } from './pages/AdminPage';
import { DraftPage } from './pages/DraftPage';
import { InvoiceDetailPage } from './pages/InvoiceDetailPage';
import { InvoiceListPage } from './pages/InvoiceListPage';
import { LoginPage } from './pages/LoginPage';
import { UploadPage } from './pages/UploadPage';
import { links, type Route, useRoute } from './router';
import type { DemoInfo, Me, Role } from './types';

export function App() {
  // undefined = still asking the server, null = not logged in.
  const [me, setMe] = useState<Me | null | undefined>(undefined);
  const [aiEnabled, setAiEnabled] = useState(false);
  const [demo, setDemo] = useState<DemoInfo | null>(null);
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

  if (me === undefined) {
    return <p className="center">Loading…</p>;
  }
  if (me === null) {
    return (
      <>
        {demo && <DemoBanner />}
        <LoginPage onLoggedIn={setMe} demo={demo} />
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
  return (
    <>
      {demo && <DemoBanner />}
      <header className="top">
        <nav aria-label="Main">
          <a href={links.invoices}>Invoices</a>
          {has('UPLOADER') && <a href={links.upload}>Upload</a>}
          {has('ADMIN') && <a href={links.admin}>Admin</a>}
        </nav>
        <div className="who">
          <span>
            {me.username} <span className="hint">({me.roles.join(', ')})</span>
          </span>
          <button type="button" className="small" onClick={logout}>
            Log out
          </button>
        </div>
      </header>
      <main>
        <Page me={me} route={route} aiEnabled={aiEnabled} />
      </main>
    </>
  );
}

function Page({ me, route, aiEnabled }: { me: Me; route: Route; aiEnabled: boolean }) {
  // These checks only hide what the user cannot use. The server enforces the roles on every request.
  switch (route.page) {
    case 'invoices':
      return <InvoiceListPage />;
    case 'invoice':
      return <InvoiceDetailPage key={route.id} me={me} id={route.id} aiEnabled={aiEnabled} />;
    case 'upload':
      return me.roles.includes('UPLOADER') ? <UploadPage aiEnabled={aiEnabled} /> : <NotAllowed role="UPLOADER" />;
    case 'draft':
      return me.roles.includes('UPLOADER') ? (
        <DraftPage key={route.id} me={me} id={route.id} />
      ) : (
        <NotAllowed role="UPLOADER" />
      );
    case 'admin':
      return me.roles.includes('ADMIN') ? <AdminPage me={me} /> : <NotAllowed role="ADMIN" />;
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
      Demo: do not upload real invoices. Everyone can see what you upload, and the data may be deleted.
    </div>
  );
}

function NotAllowed({ role }: { role: Role }) {
  return <p className="note">This page needs the {role} role. Ask an admin if you need it.</p>;
}
