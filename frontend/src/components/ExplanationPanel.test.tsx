import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api';
import type { Explanation } from '../types';
import { ExplanationPanel } from './ExplanationPanel';

const ID = '11111111-2222-3333-4444-555555555555';

const EXPLANATION: Explanation = {
  invoiceId: ID,
  whatIsWrong: 'The VAT amount does not match 19% of the net total.',
  likelyCause: 'Probably a typing mistake by the seller.',
  whatToDo: 'Ask the seller for a corrected invoice.',
  model: 'claude-opus-5-6',
  createdBy: 'ben',
  createdAt: '2026-12-25T10:00:00Z',
};

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe('ExplanationPanel', () => {
  it('asks the AI only when the person clicks, and marks the answer as AI-written', async () => {
    vi.spyOn(api, 'explanation').mockResolvedValue(null);
    const explain = vi.spyOn(api, 'explain').mockResolvedValue(EXPLANATION);
    render(<ExplanationPanel invoiceId={ID} aiEnabled={true} />);

    const button = await screen.findByRole('button', { name: 'Explain with AI' });
    expect(explain).not.toHaveBeenCalled();
    await userEvent.click(button);

    expect(explain).toHaveBeenCalledWith(ID);
    expect(await screen.findByText('Ask the seller for a corrected invoice.')).toBeTruthy();
    expect(screen.getByText('AI explanation (can be wrong)')).toBeTruthy();
  });

  it('shows a stored explanation even when AI help is now switched off', async () => {
    vi.spyOn(api, 'explanation').mockResolvedValue(EXPLANATION);
    render(<ExplanationPanel invoiceId={ID} aiEnabled={false} />);

    expect(await screen.findByText('Probably a typing mistake by the seller.')).toBeTruthy();
  });

  it('shows nothing when AI help is off and there is no explanation', async () => {
    const loaded = vi.spyOn(api, 'explanation').mockResolvedValue(null);
    const { container } = render(<ExplanationPanel invoiceId={ID} aiEnabled={false} />);

    await vi.waitFor(() => expect(loaded).toHaveBeenCalled());
    expect(container.innerHTML).toBe('');
  });
});
