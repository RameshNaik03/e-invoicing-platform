import { describe, expect, it } from 'vitest';
import { CHECKS, checkResults, explainProblem, messageWithoutAmounts, summary } from './checks';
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

describe('the message next to the amounts', () => {
  const amounts = { expected: 190, actual: 150 };

  it.each([
    ['VAT at 19% should be 190.00, but the invoice says 150.00.', 'VAT at 19%'],
    ['VAT at 7.5% should be 190.00, but the invoice says -150.00.', 'VAT at 7.5%'],
    ['Line 1 should be 190.00, but the invoice says 150.00.', 'Line 1'],
    ['Total with VAT should be 190.00, but the invoice says 150.00.', 'Total with VAT'],
    ['The VAT amounts add up to 190.00, but the VAT total is 150.00.', 'VAT total'],
    ['A new kind of sentence with 190.00.', 'A new kind of sentence with 190.00.'],
  ])('%s', (message, expected) => {
    expect(messageWithoutAmounts(finding('BR-CO-17', { message, ...amounts }))).toBe(expected);
  });

  it('knows every sentence of the server that has amounts', () => {
    // Every finding with amounts ends in "expected, actual" in the Java rules. Both sentences are covered above.
    const rules = Object.entries(JAVA).filter(([path]) => path.includes('/validation/')).map(([, source]) => source);
    const sentences = rules.flatMap((source) => [...source.matchAll(/, but the [a-zA-Z ]+/g)].map((m) => m[0].trim()));
    expect([...new Set(sentences)].sort()).toEqual([', but the VAT total is', ', but the invoice says']);
  });

  it('stays complete for an old finding without amounts', () => {
    const message = 'VAT at 19% should be 190.00, but the invoice says 150.00.';
    expect(messageWithoutAmounts(finding('BR-CO-17', { message }))).toBe(message);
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

describe('the problem in one sentence', () => {
  const vat = finding('BR-CO-17', {
    message: 'VAT at 19% should be 87.78, but the invoice says 69.30.',
    expected: 87.78,
    actual: 69.3,
  });
  const vatSentence = 'VAT at 19% is 69,30\u00a0€ on the invoice, but it should be 87,78\u00a0€.';

  it.each([
    ['nothing', [], 0, ''],
    ['amounts', [vat], 1, vatSentence],
    ['amounts and one more', [finding('BR-DE-15'), vat], 2, `${vatSentence} The app found 1 more problem.`],
    ['more problems than are listed', [vat], 300, `${vatSentence} The app found 299 more problems.`],
    ['one missing field', [finding('BR-02')], 1, 'The invoice number is missing.'],
    ['missing fields', [finding('BR-DE-15'), finding('BR-CO-25')], 2, 'The due date and buyer reference are missing.'],
    ['a problem without amounts', [finding('DUP-01')], 1, 'Message of DUP-01.'],
  ])('explains %s', (_what, findings, total, expected) => {
    expect(explainProblem(findings, total, 'EUR')).toBe(expected);
  });
});
