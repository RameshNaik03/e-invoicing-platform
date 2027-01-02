import type {
  AuditEvent,
  DashboardData,
  DemoInfo,
  Draft,
  Explanation,
  Invoice,
  InvoiceData,
  InvoiceView,
  Me,
  Role,
  SampleKind,
  Settings,
  UserSummary,
} from './types';

/** An answer from the server that is not a success. `message` is meant for the user. */
export class ApiError extends Error {
  readonly status: number;
  /** A fixed code for errors the screens act on, for example PDF_WITHOUT_INVOICE_DATA. */
  readonly code: string | undefined;

  constructor(status: number, message: string, code?: string) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

let unauthorizedHandler: () => void = () => {};

/** Called whenever the server says the user is not logged in, for example when the session expired. */
export function onUnauthorized(handler: () => void): void {
  unauthorizedHandler = handler;
}

/** The server writes the CSRF token into this cookie. Changing requests must send it back in a header. */
export function csrfToken(): string | undefined {
  const entry = document.cookie.split('; ').find((cookie) => cookie.startsWith('XSRF-TOKEN='));
  return entry ? decodeURIComponent(entry.substring('XSRF-TOKEN='.length)) : undefined;
}

const FALLBACK_MESSAGES: Record<number, string> = {
  401: 'Please log in.',
  403: 'You are not allowed to do this.',
  404: 'This was not found.',
  409: 'This conflicts with the current state. Reload and try again.',
};

async function request<T>(method: string, path: string, body?: FormData | object): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (method !== 'GET') {
    const token = csrfToken();
    if (token) {
      headers['X-XSRF-TOKEN'] = token;
    }
  }
  let payload: BodyInit | undefined;
  if (body instanceof FormData) {
    payload = body; // The browser sets the multipart Content-Type with its boundary.
  } else if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
    payload = JSON.stringify(body);
  }

  const response = await fetch(path, { method, headers, body: payload, credentials: 'same-origin' });

  if (!response.ok) {
    const { message, code } = await errorBody(response);
    // A failed login attempt is also a 401, but it must show its message, not jump back to the login page.
    if (response.status === 401 && path !== '/api/login') {
      unauthorizedHandler();
    }
    throw new ApiError(response.status, message, code);
  }
  if (response.status === 204) {
    return undefined as T;
  }
  return (await response.json()) as T;
}

async function errorBody(response: Response): Promise<{ message: string; code?: string }> {
  const fallback = FALLBACK_MESSAGES[response.status] ?? `Something went wrong (HTTP ${response.status}).`;
  try {
    const body = (await response.json()) as { message?: unknown; code?: unknown };
    const code = typeof body.code === 'string' ? body.code : undefined;
    if (typeof body.message === 'string' && body.message.length > 0) {
      return { message: body.message, code };
    }
    return { message: fallback, code };
  } catch {
    // Not JSON, for example an error page from a proxy.
  }
  return { message: fallback };
}

export const api = {
  /** Makes the server set the XSRF-TOKEN cookie before the first changing request. */
  csrf: () => request<unknown>('GET', '/api/csrf'),
  login: (username: string, password: string) => request<Me>('POST', '/api/login', { username, password }),
  logout: () => request<void>('POST', '/api/logout'),
  me: () => request<Me>('GET', '/api/me'),
  changePassword: (currentPassword: string, newPassword: string) =>
    request<Me>('POST', '/api/me/password', { currentPassword, newPassword }),

  /** The newest 100 of this view, or the next 100 after the invoice with the id `after`. */
  invoices: (view: InvoiceView = 'ALL', after?: string) =>
    request<Invoice[]>('GET', `/api/invoices?view=${view}${after ? `&after=${encodeURIComponent(after)}` : ''}`),
  dashboard: (days: 7 | 30 | 90 = 7) => request<DashboardData>('GET', `/api/dashboard?days=${days}`),
  invoice: (id: string) => request<Invoice>('GET', `/api/invoices/${encodeURIComponent(id)}`),
  history: (id: string) => request<AuditEvent[]>('GET', `/api/invoices/${encodeURIComponent(id)}/history`),
  upload: (file: File) => {
    const form = new FormData();
    form.append('file', file);
    return request<Invoice>('POST', '/api/invoices', form);
  },
  approve: (id: string, comment: string) =>
    request<Invoice>('POST', `/api/invoices/${encodeURIComponent(id)}/approve`, { comment }),
  reject: (id: string, reason: string) =>
    request<Invoice>('POST', `/api/invoices/${encodeURIComponent(id)}/reject`, { reason }),

  users: () => request<UserSummary[]>('GET', '/api/users'),
  createUser: (username: string, password: string, roles: Role[]) =>
    request<UserSummary>('POST', '/api/users', { username, password, roles }),
  resetPassword: (username: string, password: string) =>
    request<UserSummary>('POST', `/api/users/${encodeURIComponent(username)}/password`, { password }),
  disableUser: (username: string) =>
    request<UserSummary>('POST', `/api/users/${encodeURIComponent(username)}/disable`),
  auditEvents: () => request<AuditEvent[]>('GET', '/api/audit-events'),

  settings: () => request<Settings>('GET', '/api/settings'),
  /** Needs no login, so the login page can show the demo logins. */
  demo: () => request<DemoInfo>('GET', '/api/demo'),
  /** Only on a demo server, instead of an upload. */
  createSample: (kind: SampleKind) => request<Invoice>('POST', '/api/demo/invoices', { kind }),
  /** The stored explanation, or null if nobody asked for one yet. */
  explanation: async (id: string) => {
    try {
      return await request<Explanation>('GET', `/api/invoices/${encodeURIComponent(id)}/explanation`);
    } catch (error) {
      if (error instanceof ApiError && error.status === 404) {
        return null;
      }
      throw error;
    }
  },
  explain: (id: string) => request<Explanation>('POST', `/api/invoices/${encodeURIComponent(id)}/explanation`),
  createDraft: (file: File) => {
    const form = new FormData();
    form.append('file', file);
    return request<Draft>('POST', '/api/drafts', form);
  },
  draft: (id: string) => request<Draft>('GET', `/api/drafts/${encodeURIComponent(id)}`),
  invoiceFileUrl: (id: string) => `/api/invoices/${encodeURIComponent(id)}/file`,
  draftFileUrl: (id: string) => `/api/drafts/${encodeURIComponent(id)}/file`,
  confirmDraft: (id: string, data: InvoiceData) =>
    request<Invoice>('POST', `/api/drafts/${encodeURIComponent(id)}/confirm`, data),
  discardDraft: (id: string) => request<Draft>('POST', `/api/drafts/${encodeURIComponent(id)}/discard`),
};
