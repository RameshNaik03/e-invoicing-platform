import { cleanup, render, screen, within } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import { money } from '../format';
import { finding } from '../testData';
import { ChecksPanel } from './ChecksPanel';
import { ExampleExplanation } from './ExampleExplanation';

afterEach(cleanup);

describe('ChecksPanel', () => {
  it('shows the amounts of a finding and the other checks as passed', () => {
    render(<ChecksPanel findings={[finding('BR-CO-17', { actual: 150, expected: 190 })]} currency="EUR" />);

    expect(screen.getByText('6 checks, 1 problem')).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'VAT is wrong' })).toBeTruthy();
    const value = (term: string) => screen.getByText(term).nextElementSibling?.textContent;
    expect(value('On the invoice')).toBe(money(150, 'EUR'));
    expect(value('Should be')).toBe(money(190, 'EUR'));
    expect(screen.getByText('BR-CO-17')).toBeTruthy();
    const passed = within(screen.getByRole('list')).getAllByRole('listitem');
    expect(passed.map((item) => item.textContent)).toEqual([
      'Required fieldsPassed',
      'Line amountsPassed',
      'TotalsPassed',
      'DatesPassed',
      'DuplicatesPassed',
    ]);
  });

  it('shows only the message of an old finding, even if the message contains amounts', () => {
    const message = 'The VAT amount is 150.00 but should be 190.00.';
    render(<ChecksPanel findings={[finding('BR-CO-17', { message })]} currency="EUR" />);

    expect(screen.getByText(message)).toBeTruthy();
    expect(screen.queryByText('On the invoice')).toBeNull();
    expect(screen.queryByText('Should be')).toBeNull();
  });

  it('gives the real number of problems and says that the list is shortened', () => {
    render(<ChecksPanel findings={[finding('LINE-03'), finding('BR-CO-14')]} total={9000} currency="EUR" />);
    expect(screen.getByText('6 checks, 9000 problems')).toBeTruthy();
    expect(screen.getByText(/Only 2 of 9000 problems are listed here/)).toBeTruthy();
    cleanup();

    render(<ChecksPanel findings={[finding('LINE-03')]} total={1} currency="EUR" />);
    expect(screen.queryByText(/Shortened list/)).toBeNull();
  });

  it('shows an amount of zero', () => {
    render(<ChecksPanel findings={[finding('BR-CO-14', { actual: 0, expected: 190 })]} currency="EUR" />);
    expect(screen.getByText('On the invoice').nextElementSibling?.textContent).toBe(money(0, 'EUR'));
  });
});

describe('ExampleExplanation', () => {
  it('says that the text was prepared in advance', () => {
    render(<ExampleExplanation findings={[finding('BR-CO-17')]} />);
    expect(screen.getByRole('heading').textContent).toBe('Example of an AI explanation, prepared in advance');
  });

  it('shows nothing for problems it was not written for', () => {
    const { container } = render(<ExampleExplanation findings={[finding('BR-CO-17'), finding('DUP-01')]} />);
    expect(container.innerHTML).toBe('');
  });
});
