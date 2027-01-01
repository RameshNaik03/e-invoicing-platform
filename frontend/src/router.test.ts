import { describe, expect, it } from 'vitest';
import { parseRoute } from './router';

describe('parseRoute', () => {
  it('reads the pages from the URL hash', () => {
    expect(parseRoute('')).toEqual({ page: 'dashboard' });
    expect(parseRoute('#/dashboard')).toEqual({ page: 'dashboard' });
    expect(parseRoute('#/invoices')).toEqual({ page: 'invoices' });
    expect(parseRoute('#/upload')).toEqual({ page: 'upload' });
    expect(parseRoute('#/waiting')).toEqual({ page: 'waiting' });
    expect(parseRoute('#/problems')).toEqual({ page: 'problems' });
    expect(parseRoute('#/audit')).toEqual({ page: 'audit' });
    expect(parseRoute('#/users')).toEqual({ page: 'users' });
    expect(parseRoute('#/admin')).toEqual({ page: 'users' });
    expect(parseRoute('#/password')).toEqual({ page: 'password' });
    expect(parseRoute('#/invoices/11111111-2222-3333-4444-555555555555')).toEqual({
      page: 'invoice',
      id: '11111111-2222-3333-4444-555555555555',
    });
  });

  it('reads the draft page', () => {
    expect(parseRoute('#/drafts/99999999-8888-7777-6666-555555555555')).toEqual({
      page: 'draft',
      id: '99999999-8888-7777-6666-555555555555',
    });
    expect(parseRoute('#/drafts/abc')).toEqual({ page: 'not-found' });
  });

  it('accepts only real invoice ids', () => {
    expect(parseRoute('#/invoices/../users')).toEqual({ page: 'not-found' });
    expect(parseRoute('#/invoices/123')).toEqual({ page: 'not-found' });
    expect(parseRoute('#/nothing')).toEqual({ page: 'not-found' });
  });
});
