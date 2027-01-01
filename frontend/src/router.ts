import { useEffect, useState } from 'react';

/** The pages of the app. The URL hash holds the page, so links, reload and the back button all work. */
export type Route =
  | { page: 'dashboard' }
  | { page: 'invoices' }
  | { page: 'invoice'; id: string }
  | { page: 'upload' }
  | { page: 'waiting' }
  | { page: 'problems' }
  | { page: 'audit' }
  | { page: 'users' }
  | { page: 'password' }
  | { page: 'draft'; id: string }
  | { page: 'not-found' };

const INVOICE = /^#\/invoices\/([0-9a-fA-F-]{36})$/;
const DRAFT = /^#\/drafts\/([0-9a-fA-F-]{36})$/;

export function parseRoute(hash: string): Route {
  if (hash === '' || hash === '#' || hash === '#/') {
    return { page: 'dashboard' };
  }
  if (hash === '#/dashboard') {
    return { page: 'dashboard' };
  }
  if (hash === '#/invoices') {
    return { page: 'invoices' };
  }
  const invoice = INVOICE.exec(hash);
  if (invoice) {
    return { page: 'invoice', id: invoice[1] };
  }
  const draft = DRAFT.exec(hash);
  if (draft) {
    return { page: 'draft', id: draft[1] };
  }
  if (hash === '#/upload') {
    return { page: 'upload' };
  }
  if (hash === '#/waiting') {
    return { page: 'waiting' };
  }
  if (hash === '#/problems') {
    return { page: 'problems' };
  }
  if (hash === '#/audit') {
    return { page: 'audit' };
  }
  if (hash === '#/users' || hash === '#/admin') {
    return { page: 'users' };
  }
  if (hash === '#/password') {
    return { page: 'password' };
  }
  return { page: 'not-found' };
}

export function useRoute(): Route {
  const [route, setRoute] = useState(() => parseRoute(window.location.hash));
  useEffect(() => {
    const update = () => setRoute(parseRoute(window.location.hash));
    window.addEventListener('hashchange', update);
    return () => window.removeEventListener('hashchange', update);
  }, []);
  return route;
}

export const links = {
  dashboard: '#/dashboard',
  invoices: '#/invoices',
  invoice: (id: string) => `#/invoices/${id}`,
  upload: '#/upload',
  waiting: '#/waiting',
  problems: '#/problems',
  audit: '#/audit',
  users: '#/users',
  admin: '#/users',
  password: '#/password',
  draft: (id: string) => `#/drafts/${id}`,
};

export function navigate(hash: string): void {
  window.location.hash = hash;
}
