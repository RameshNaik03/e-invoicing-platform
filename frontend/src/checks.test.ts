import { describe, expect, it } from 'vitest';
import { CHECKS, checkResults, summary } from './checks';
import { finding } from './testData';

/** The Java source itself, so a new rule on the server cannot be forgotten here. */
const JAVA = import.meta.glob<string>('../../src/main/java/**/*.java', {
  query: '?raw',
  import: 'default',
  eager: true,
});

/** Every code the server can report: the first text in Finding.error(...) and in the rules' two helpers. */
function serverCodes(): string[] {
  const calls = /(?:Finding\.(?:error|warning)|require|compare)\(\s*(?:findings,\s*)?"([^"]+)"/g;
  const codes = Object.values(JAVA).flatMap((source) => [...source.matchAll(calls)].map((match) => match[1]));
  return [...new Set(codes)].sort();
}

/** Everything in the rules that looks like a code, however it is passed on. */
function codeLikeTexts(): string[] {
  const rules = Object.entries(JAVA).filter(([path]) => path.includes('/validation/'));
  const texts = rules.flatMap(([, source]) => [...source.matchAll(/"([A-Z]+(?:-[A-Z0-9]+)+)"/g)].map((m) => m[1]));
  return [...new Set(texts)].sort();
}

describe('the six checks', () => {
  it('are the six of the design, in order', () => {
    expect(CHECKS.map((check) => check.label)).toEqual([
      'Required fields',
      'Line amounts',
      'VAT',
      'Totals',
      'Dates',
      'Duplicates',
    ]);
  });

  it('cover every code of the server, each exactly once', () => {
    const codes = serverCodes();
    expect(codes).toContain('BR-CO-17');
    expect(codes).toContain('DUP-01');
    expect(codeLikeTexts().filter((code) => !codes.includes(code))).toEqual([]);

    // Equal lists: nothing missing, nothing twice, and nothing left over from a rule that no longer exists.
    expect(CHECKS.flatMap((check) => check.codes).sort()).toEqual(codes);
  });

  it('fail only where a finding belongs', () => {
    const results = checkResults([finding('BR-CO-17'), finding('BR-CO-25')]);
    expect(results.filter((r) => r.findings.length > 0).map((r) => r.check.label)).toEqual(['Required fields', 'VAT']);
    expect(results.length).toBe(6);
  });

  it('never hide an unknown code', () => {
    const results = checkResults([finding('NEW-01')]);
    expect(results.at(-1)?.check.label).toBe('Other');
    expect(results.at(-1)?.findings.length).toBe(1);
  });
});

describe('the short summary', () => {
  it.each([
    [[], 'No problems found'],
    [['BR-CO-17'], 'VAT is wrong'],
    [['BR-DE-15', 'BR-CO-25'], 'Due date and buyer reference missing'],
    [['BR-02'], 'Invoice number missing'],
    [['BR-02', 'BR-03', 'BR-05'], '3 required fields missing'],
    [['BR-02', 'DUP-01'], 'Invoice number missing. Possible duplicate'],
  ])('%j is "%s"', (codes, expected) => {
    expect(summary(codes.map((code) => finding(code)))).toBe(expected);
  });

  it('has a name for every required field', () => {
    for (const code of CHECKS[0].codes) {
      expect(summary([finding(code)]), code).toMatch(/^[A-Z].+ missing$/);
    }
  });
});
