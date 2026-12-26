import type { Finding } from '../types';

/**
 * AI help is always off in the demo, so visitors see a text written for each sample invoice instead. The label
 * says so. Shown only for exactly the problems it was written for.
 */
const EXAMPLES: { codes: string[]; text: string }[] = [
  {
    codes: ['BR-CO-17'],
    text: 'The seller probably used an old or wrong VAT amount. Ask for a corrected invoice before you pay.',
  },
  {
    codes: ['BR-CO-25', 'BR-DE-15'],
    text:
      'The seller probably left out the due date and your buyer reference. Without them you do not know when to pay ' +
      'or which order this belongs to. Ask for a complete invoice.',
  },
];

export function ExampleExplanation({ findings }: { findings: Finding[] }) {
  const codes = findings.map((finding) => finding.code).sort().join();
  const example = EXAMPLES.find((candidate) => candidate.codes.join() === codes);
  if (!example) {
    return null;
  }
  return (
    <section className="ai-box" aria-label="Example of an AI explanation">
      <h3>Example of an AI explanation, prepared in advance</h3>
      <p>{example.text}</p>
    </section>
  );
}
