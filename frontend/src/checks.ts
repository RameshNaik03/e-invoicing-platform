import { money } from './format';
import type { Finding } from './types';

/** One of the checks the app does. Every finding code of the server belongs to exactly one of them. */
export interface Check {
  key: string;
  label: string;
  /** The headline when this check found a problem. */
  problem: string;
  codes: string[];
}

export const CHECKS: Check[] = [
  {
    key: 'required',
    label: 'Required fields',
    problem: 'Information is missing',
    codes: [
      'BR-01', 'BR-02', 'BR-03', 'BR-05', 'BR-06', 'BR-07', 'BR-12', 'BR-13', 'BR-14', 'BR-15', 'BR-CO-25', 'BR-DE-15',
    ],
  },
  {
    key: 'lines',
    label: 'Line amounts',
    problem: 'Line amounts are wrong',
    // BR-16: without lines there was nothing to check, so this must not look like a pass.
    codes: ['LINE-01', 'LINE-02', 'LINE-03', 'BR-16'],
  },
  {
    key: 'vat',
    label: 'VAT',
    problem: 'VAT is wrong',
    // BR-CO-18: the VAT breakdown is missing, so this must not look like a pass either.
    codes: ['VAT-01', 'VAT-02', 'BR-CO-14', 'BR-CO-17', 'BR-CO-18'],
  },
  {
    key: 'totals',
    label: 'Totals',
    problem: 'Totals are wrong',
    codes: ['BR-CO-10', 'BR-CO-13', 'BR-CO-15', 'BR-CO-16'],
  },
  { key: 'dates', label: 'Dates', problem: 'Dates are wrong', codes: ['DATE-01'] },
  { key: 'duplicates', label: 'Duplicates', problem: 'Possible duplicate', codes: ['DUP-01'] },
];

/** Catches a code this version of the screens does not know, so it is never hidden behind six passes. */
const OTHER: Check = { key: 'other', label: 'Other', problem: 'Another problem', codes: [] };

export interface CheckResult {
  check: Check;
  findings: Finding[];
}

/** The six checks in their fixed order, plus "Other" only if there is an unknown code. */
export function checkResults(findings: Finding[]): CheckResult[] {
  const results = CHECKS.map((check) => ({
    check,
    findings: findings.filter((finding) => check.codes.includes(finding.code)),
  }));
  const unknown = findings.filter((finding) => !CHECKS.some((check) => check.codes.includes(finding.code)));
  return unknown.length > 0 ? [...results, { check: OTHER, findings: unknown }] : results;
}

/**
 * What a finding is about, for example "VAT at 19%". The page shows the amounts themselves from the finding's own
 * fields, so the sentence with the same amounts is left out. A sentence this does not know is shown in full.
 */
export function messageWithoutAmounts({ message, expected, actual }: Finding): string {
  if (expected === null || actual === null) {
    return message;
  }
  return message
    .replace(/ should be \S+, but the invoice says \S+\.$/, '')
    .replace(/^The VAT amounts add up to \S+, but the VAT total is \S+\.$/, 'VAT total');
}

export function problemCount(count: number): string {
  return count === 1 ? '1 problem' : `${count} problems`;
}

/** Short names for "... missing" in the list, in the order they are shown. */
const MISSING: [code: string, name: string][] = [
  ['BR-01', 'specification'],
  ['BR-02', 'invoice number'],
  ['BR-03', 'issue date'],
  ['BR-CO-25', 'due date'],
  ['BR-05', 'currency'],
  ['BR-06', 'seller name'],
  ['BR-07', 'buyer name'],
  ['BR-DE-15', 'buyer reference'],
  ['BR-12', 'sum of lines'],
  ['BR-13', 'total without VAT'],
  ['BR-14', 'total with VAT'],
  ['BR-15', 'amount due'],
];

/** One short line for the list, for example "Due date and buyer reference missing". */
export function summary(findings: Finding[]): string {
  if (findings.length === 0) {
    return 'No problems found';
  }
  return checkResults(findings)
    .filter((result) => result.findings.length > 0)
    .map((result) => (result.check.key === 'required' ? missingFields(result.findings) : result.check.problem))
    .join('. ');
}

/** The wrong and the correct amount of the first finding that has both, or null. */
export function wrongAmount(findings: Finding[], currency: string | null): string | null {
  const found = findings.find((finding) => finding.expected !== null && finding.actual !== null);
  return found ? `${money(found.actual, currency)}, should be ${money(found.expected, currency)}` : null;
}

/**
 * The problem in one sentence, with the numbers if the app compared two amounts. More problems get a second, short
 * sentence. Empty without a problem.
 */
export function explainProblem(findings: Finding[], total: number, currency: string | null): string {
  if (findings.length === 0) {
    return '';
  }
  const compared = findings.find((finding) => finding.expected !== null && finding.actual !== null);
  const missing = missingNames(findings);
  let sentence: string;
  let explained = 1;
  if (compared) {
    const about = messageWithoutAmounts(compared);
    sentence =
      about === compared.message
        ? about
        : `${about} is ${money(compared.actual, currency)} on the invoice, but it should be ${money(compared.expected, currency)}.`;
  } else if (missing.length > 0) {
    const last = missing[missing.length - 1];
    const list = missing.length === 1 ? last : `${missing.slice(0, -1).join(', ')} and ${last}`;
    sentence = `The ${list} ${missing.length === 1 ? 'is' : 'are'} missing.`;
    explained = missing.length;
  } else {
    sentence = findings[0].message;
  }
  const more = total - explained;
  return more > 0 ? `${sentence} The app found ${more === 1 ? '1 more problem' : `${more} more problems`}.` : sentence;
}

function missingNames(findings: Finding[]): string[] {
  return MISSING.filter(([code]) => findings.some((finding) => finding.code === code)).map(([, name]) => name);
}

function missingFields(findings: Finding[]): string {
  const names = missingNames(findings);
  if (names.length > 2) {
    return `${names.length} required fields missing`;
  }
  const joined = names.join(' and ');
  return `${joined.charAt(0).toUpperCase()}${joined.slice(1)} missing`;
}
