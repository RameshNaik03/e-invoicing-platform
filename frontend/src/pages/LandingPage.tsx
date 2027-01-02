import { useEffect, useRef, useState } from 'react';
import { LoginForm, loginProblem, logIn } from '../components/LoginForm';
import { money } from '../format';
import type { DemoInfo, Me } from '../types';

/** The invented example. Its VAT is 15% of the total without VAT, not the 19% it claims. */
const EXAMPLE = {
  seller: 'Beispiel Druck GmbH',
  buyer: 'Beispiel Kunde AG',
  number: 'BD-5531',
  lines: [
    { item: '2.000 flyers', amount: 310 },
    { item: '500 business cards', amount: 92 },
    { item: 'Delivery', amount: 60 },
  ],
  net: 462,
  vat: 69.3,
  correctVat: 87.78,
  gross: 531.3,
};

const euro = (amount: number) => money(amount, 'EUR');

type Answer = 'yes' | 'no';

/** What everyone sees before logging in: a small test, what the app does, and the login. */
export function LandingPage({ onLoggedIn, demo = null }: { onLoggedIn: (me: Me) => void; demo?: DemoInfo | null }) {
  const [answer, setAnswer] = useState<Answer | null>(null);
  const result = useRef<HTMLHeadingElement>(null);
  const firstAnswer = useRef<HTMLButtonElement>(null);
  const start = useRef<HTMLDivElement>(null);
  const wasAnswered = useRef(false);
  const starts = demoStarts(demo);

  // The buttons disappear with the answer, so the focus has to move on: to the result, and back again.
  useEffect(() => {
    if (answer) {
      wasAnswered.current = true;
      result.current?.focus();
    } else if (wasAnswered.current) {
      firstAnswer.current?.focus();
    }
  }, [answer]);

  return (
    <div className="landing">
      <header className="topbar">
        <div className="topbar-row">
          <span className="brand">E-invoicing platform</span>
          <button type="button" className="secondary" onClick={() => document.getElementById('username')?.focus()}>
            Go to login
          </button>
        </div>
      </header>
      <main>
        <section className="quiz" aria-label="Example invoice">
          <div className="quiz-inner">
            <h1 className="quiz-question">Would you pay this invoice?</h1>
            <ExampleInvoice answered={answer !== null} />
            <div className="quiz-answer">
              {answer === null ? (
                <div className="actions">
                  <button ref={firstAnswer} type="button" onClick={() => setAnswer('yes')}>Yes, pay it</button>
                  <button type="button" className="secondary" onClick={() => setAnswer('no')}>
                    No, something is wrong
                  </button>
                </div>
              ) : (
                <>
                  <h2 ref={result} tabIndex={-1}>
                    {answer === 'yes' ? 'You just approved a wrong invoice.' : 'You are right. The VAT is wrong.'}
                  </h2>
                  <p>This app checks the VAT for you. Then a person decides, never the app.</p>
                  <div className="actions">
                    {starts.length > 0 && (
                      <button type="button" onClick={() => start.current?.querySelector('button')?.focus()}>
                        Try the app with sample invoices
                      </button>
                    )}
                    <button type="button" className="secondary" onClick={() => setAnswer(null)}>Look again</button>
                  </div>
                </>
              )}
            </div>
          </div>
        </section>

        <div className="landing-more">
          {starts.length > 0 && (
            <section aria-label="Demo logins" ref={start} className="demo-starts">
              <h2>Try it with sample invoices</h2>
              <p>Create a sample invoice as uploader. Then decide on it as approver.</p>
              <DemoStarts starts={starts} password={demo?.password ?? ''} onLoggedIn={onLoggedIn} />
            </section>
          )}
          <div className="landing-columns">
            <section aria-labelledby="can">
              <h2 id="can">What the app can do</h2>
              <ul>
                <li>Read German e-invoices: XRechnung files and ZUGFeRD PDFs.</li>
                <li>Check required fields, line amounts, VAT, totals and dates.</li>
                <li>Find an invoice number that the same seller already used.</li>
                <li>Stop people from approving invoices they uploaded.</li>
                <li>Record every decision.</li>
              </ul>
            </section>
            <section aria-labelledby="cannot">
              <h2 id="cannot">What it cannot do</h2>
              <ul>
                <li>Pay invoices.</li>
                <li>Approve or reject an invoice. Only a person can.</li>
                <li>Know if you ordered the goods.</li>
                <li>Replace a full official XRechnung validation.</li>
                <li>Read credit notes.</li>
              </ul>
            </section>
            <section className="panel" aria-labelledby="login-heading">
              <h2 id="login-heading">Log in</h2>
              <LoginForm onLoggedIn={onLoggedIn} />
            </section>
          </div>
        </div>
      </main>
    </div>
  );
}

function ExampleInvoice({ answered }: { answered: boolean }) {
  return (
    <article className="paper" aria-label={`Invoice ${EXAMPLE.number} from ${EXAMPLE.seller}`}>
      <div className="paper-head">
        <strong>{EXAMPLE.seller}</strong>
        <span>Invoice {EXAMPLE.number}</span>
      </div>
      <p>To {EXAMPLE.buyer}</p>
      <dl>
        {EXAMPLE.lines.map((line) => (
          <div key={line.item}>
            <dt>{line.item}</dt>
            <dd>{euro(line.amount)}</dd>
          </div>
        ))}
        <div className="paper-sum">
          <dt>Without VAT</dt>
          <dd>{euro(EXAMPLE.net)}</dd>
        </div>
        <div>
          <dt>VAT 19%</dt>
          <dd>
            <span className="circled">
              {euro(EXAMPLE.vat)}
              {answered && (
                <svg viewBox="0 0 120 50" preserveAspectRatio="none" aria-hidden="true" data-testid="red-circle">
                  <path
                    pathLength="1"
                    d="M84 6C55 0 16 4 7 20c-8 15 20 25 52 25 33 0 57-9 55-23C112 8 78 2 40 8"
                  />
                </svg>
              )}
            </span>
            {answered && <strong className="correction">Should be {euro(EXAMPLE.correctVat)}</strong>}
          </dd>
        </div>
        <div className="paper-total">
          <dt>Total</dt>
          <dd>{euro(EXAMPLE.gross)}</dd>
        </div>
      </dl>
    </article>
  );
}

interface Start {
  username: string;
  label: string;
}

/** The demo users the server really has. Without them, or without their password, there is nothing to start. */
function demoStarts(demo: DemoInfo | null): Start[] {
  if (!demo?.users || !demo.password) {
    return [];
  }
  return Object.keys(demo.users).map((username) => ({
    username,
    label: `Start as ${username.replace(/^demo-/, '')}`,
  }));
}

function DemoStarts({ starts, password, onLoggedIn }: {
  starts: Start[];
  password: string;
  onLoggedIn: (me: Me) => void;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function begin(username: string) {
    setBusy(true);
    setError(null);
    try {
      onLoggedIn(await logIn(username, password));
    } catch (failure) {
      setError(loginProblem(failure));
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <div className="actions">
        {starts.map(({ username, label }) => (
          <button key={username} type="button" disabled={busy} onClick={() => begin(username)}>{label}</button>
        ))}
      </div>
      {error && <p className="error" role="alert">{error}</p>}
    </>
  );
}
