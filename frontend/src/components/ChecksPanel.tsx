import type { ReactNode } from 'react';
import { CHECKS, checkResults, messageWithoutAmounts, problemCount } from '../checks';
import { money } from '../format';
import type { Finding } from '../types';
import { CheckIcon } from './Icons';

/** The green half: what the app checked by itself. Problems first, then the checks that passed. */
export function ChecksPanel({ findings, total = findings.length, currency, children }: {
  findings: Finding[];
  /** The real number of problems, if not all of them are in findings. */
  total?: number;
  currency: string | null;
  children?: ReactNode;
}) {
  const results = checkResults(findings);
  const failed = results.filter((result) => result.findings.length > 0);
  const passed = results.filter((result) => result.findings.length === 0);
  return (
    <section className="half app-half" aria-label="The app checked">
      <h2>The app checked</h2>
      <p className="sub">
        {CHECKS.length} checks, {findings.length === 0 ? 'no problems' : problemCount(total)}
      </p>
      {total > findings.length && (
        <p className="note">
          <strong>Shortened list.</strong> Only {findings.length} of {total} problems are listed here, with at least one of
          each kind.
        </p>
      )}
      {failed.map(({ check, findings: found }) => (
        <div key={check.key} className="problem">
          <h3>{check.problem}</h3>
          {found.map((finding, index) => (
            <FindingDetails key={index} finding={finding} currency={currency} />
          ))}
        </div>
      ))}
      <ul className="checks">
        {passed.map(({ check }) => (
          <li key={check.key}>
            <CheckIcon />
            <span className="check-name">{check.label}</span>
            <span className="check-result">Passed</span>
          </li>
        ))}
      </ul>
      {children}
    </section>
  );
}

function FindingDetails({ finding, currency }: { finding: Finding; currency: string | null }) {
  const { actual, expected } = finding;
  return (
    <div className="finding">
      {actual !== null && expected !== null && (
        <dl className="amounts">
          <div>
            <dt>On the invoice</dt>
            <dd>{money(actual, currency)}</dd>
          </div>
          <div>
            <dt>Should be</dt>
            <dd>{money(expected, currency)}</dd>
          </div>
        </dl>
      )}
      <p>{messageWithoutAmounts(finding)}</p>
      <code>{finding.code}</code>
    </div>
  );
}

/** The six checks without a result, for pages where the app has nothing to check yet. */
export function ChecksPreview({ children }: { children: ReactNode }) {
  return (
    <section className="half app-half" aria-label="What the app checks">
      <h2>The app checks</h2>
      <p className="sub">{children}</p>
      <ul className="checks">
        {CHECKS.map((check) => (
          <li key={check.key}>
            <span className="check-name">{check.label}</span>
          </li>
        ))}
      </ul>
    </section>
  );
}
