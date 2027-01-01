import { describe, expect, it } from 'vitest';
import { date, dateTime, day, initial, money } from './format';

describe('format', () => {
  it('writes money and dates as in Germany', () => {
    expect(money(1190, 'EUR')).toBe('1.190,00\u00a0€');
    expect(money(1190, null)).toBe('1.190,00');
    expect(money(null, 'EUR')).toBe('–');
    expect(date('2026-12-01')).toBe('01.12.2026');
    expect(date(null)).toBe('–');
    expect(day('2026-12-31T23:30:00Z')).toBe('01.01.2027');
    expect(dateTime('2026-12-31T23:30:00Z')).toContain('01.01.2027');
  });

  it('gives the two demo users different letters', () => {
    expect([initial('demo-uploader'), initial('demo-approver'), initial('ben')]).toEqual(['U', 'A', 'B']);
  });
});
