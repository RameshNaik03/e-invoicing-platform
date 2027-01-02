import { cleanup, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api';
import { approver, DEMO, invoice, uploader } from '../testData';
import { DecisionPanel } from './DecisionPanel';

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

const choose = (name: 'Reject' | 'Approve') => userEvent.click(screen.getByRole('radio', { name }));

describe('DecisionPanel', () => {
  it('suggests no decision and sends nothing until one is chosen', async () => {
    const approve = vi.spyOn(api, 'approve');
    const reject = vi.spyOn(api, 'reject');
    render(<DecisionPanel me={approver} invoice={invoice()} onDecided={() => {}} />);
    expect(screen.getAllByRole<HTMLInputElement>('radio').map((radio) => radio.checked)).toEqual([false, false]);
    expect(screen.getAllByRole('button').length).toBe(1);

    await userEvent.click(screen.getByRole('button', { name: 'Save decision' }));

    expect(screen.getByRole('alert').textContent).toBe('Choose reject or approve first.');
    expect(approve).not.toHaveBeenCalled();
    expect(reject).not.toHaveBeenCalled();
  });

  it('shows the four-eyes rule instead of buttons on your own upload', () => {
    const both = {
      username: 'anna',
      roles: ['UPLOADER' as const, 'APPROVER' as const],
      companyName: 'Example Company',
    };
    render(<DecisionPanel me={both} invoice={invoice()} onDecided={() => {}} />);

    expect(screen.getByText('You uploaded this invoice, so another approver must decide on it.')).toBeTruthy();
    expect(screen.queryByRole('button')).toBeNull();
  });

  it.each([
    ['APPROVED' as const, 'Approved. This decision is final.'],
    ['REJECTED' as const, 'Rejected. This decision is final.'],
  ])('says that a decision is final: %s', (status, text) => {
    for (const me of [approver, uploader]) {
      render(<DecisionPanel me={me} invoice={invoice({ status, decidedBy: 'ben' })} onDecided={() => {}} />);
      expect(screen.getByText(text)).toBeTruthy();
      expect(screen.queryByRole('button')).toBeNull();
      cleanup();
    }
  });

  it('is not shown at all to users without the approver role', () => {
    const { container } = render(<DecisionPanel me={uploader} invoice={invoice()} onDecided={() => {}} />);
    expect(container.innerHTML).toBe('');
  });

  it('asks for a reason before rejecting, without calling the server', async () => {
    const reject = vi.spyOn(api, 'reject');
    render(<DecisionPanel me={approver} invoice={invoice()} onDecided={() => {}} />);

    await choose('Reject');
    await userEvent.click(screen.getByRole('button', { name: 'Reject invoice' }));

    expect(screen.getByRole('alert').textContent).toBe('A reason is required to reject an invoice.');
    expect(reject).not.toHaveBeenCalled();
  });

  it('asks for a comment before approving an invoice with problems', async () => {
    const approve = vi.spyOn(api, 'approve');
    render(<DecisionPanel me={approver} invoice={invoice({ status: 'NEEDS_REVIEW' })} onDecided={() => {}} />);

    await choose('Approve');
    await userEvent.click(screen.getByRole('button', { name: 'Approve anyway' }));

    expect(screen.getByRole('alert').textContent).toContain('Write a comment');
    expect(approve).not.toHaveBeenCalled();
  });

  it('rejects with the reason and reports the updated invoice', async () => {
    const rejected = invoice({ status: 'REJECTED', decidedBy: 'ben', decisionComment: 'Wrong buyer' });
    const reject = vi.spyOn(api, 'reject').mockResolvedValue(rejected);
    const onDecided = vi.fn();
    render(<DecisionPanel me={approver} invoice={invoice()} onDecided={onDecided} />);

    await choose('Reject');
    await userEvent.type(screen.getByLabelText('Your reason'), '  Wrong buyer ');
    await userEvent.click(screen.getByRole('button', { name: 'Reject invoice' }));

    expect(reject).toHaveBeenCalledWith('11111111-2222-3333-4444-555555555555', 'Wrong buyer');
    expect(onDecided).toHaveBeenCalledWith(rejected);
  });

  const reasons = () => screen.getAllByRole('option').map((option) => option.textContent);

  it('offers only the fixed reasons for the chosen decision in the demo', async () => {
    const rejected = invoice({ status: 'REJECTED', decisionComment: 'Wrong VAT amount' });
    const reject = vi.spyOn(api, 'reject').mockResolvedValue(rejected);
    render(
      <DecisionPanel me={approver} invoice={invoice({ status: 'NEEDS_REVIEW' })} onDecided={() => {}} demo={DEMO} />,
    );

    expect(screen.queryByRole('textbox')).toBeNull();
    expect(screen.getByLabelText<HTMLSelectElement>('Your reason').disabled).toBe(true);
    await choose('Reject');
    expect(reasons()).toEqual(['Choose a reason', 'Wrong VAT amount', 'Not our order']);
    await userEvent.selectOptions(screen.getByLabelText('Your reason'), 'Wrong VAT amount');
    await userEvent.click(screen.getByRole('button', { name: 'Reject invoice' }));

    expect(reject).toHaveBeenCalledWith('11111111-2222-3333-4444-555555555555', 'Wrong VAT amount');
  });

  it('never sends a reject reason with an approval in the demo', async () => {
    const approve = vi.spyOn(api, 'approve').mockResolvedValue(invoice({ status: 'APPROVED' }));
    render(
      <DecisionPanel me={approver} invoice={invoice({ status: 'NEEDS_REVIEW' })} onDecided={() => {}} demo={DEMO} />,
    );
    await choose('Reject');
    await userEvent.selectOptions(screen.getByLabelText('Your reason'), 'Wrong VAT amount');

    await choose('Approve');
    await userEvent.click(screen.getByRole('button', { name: 'Approve anyway' }));

    expect(approve).not.toHaveBeenCalled();
    expect(reasons()).toEqual(['Choose a reason', 'Checked with the supplier']);
    expect(screen.getByLabelText<HTMLSelectElement>('Your reason').value).toBe('');
    expect(screen.getByRole('alert').textContent).toContain('Write a comment');

    await userEvent.selectOptions(screen.getByLabelText('Your reason'), 'Checked with the supplier');
    await userEvent.click(screen.getByRole('button', { name: 'Approve anyway' }));

    expect(approve).toHaveBeenCalledWith('11111111-2222-3333-4444-555555555555', 'Checked with the supplier');
  });

  it('approves a demo invoice without problems without a reason', async () => {
    const approve = vi.spyOn(api, 'approve').mockResolvedValue(invoice({ status: 'APPROVED' }));
    render(<DecisionPanel me={approver} invoice={invoice()} onDecided={() => {}} demo={DEMO} />);

    await choose('Approve');
    expect(reasons()).toEqual(['No reason', 'Checked with the supplier']);
    await userEvent.click(screen.getByRole('button', { name: 'Approve invoice' }));

    expect(approve).toHaveBeenCalledWith('11111111-2222-3333-4444-555555555555', '');
  });

  it('keeps the free text outside the demo', () => {
    render(<DecisionPanel me={approver} invoice={invoice()} onDecided={() => {}} />);
    expect(screen.getByRole('textbox', { name: 'Your reason' })).toBeTruthy();
    expect(screen.queryByRole('combobox')).toBeNull();
  });

  it('shows the server message when someone else decided first', async () => {
    const { ApiError } = await import('../api');
    vi.spyOn(api, 'approve').mockRejectedValue(
      new ApiError(409, 'Someone else decided on this invoice a moment ago. Reload it to see the decision.'),
    );
    render(<DecisionPanel me={approver} invoice={invoice()} onDecided={() => {}} />);

    await choose('Approve');
    await userEvent.click(screen.getByRole('button', { name: 'Approve invoice' }));

    expect(screen.getByRole('alert').textContent).toBe(
      'Someone else decided on this invoice a moment ago. Reload it to see the decision.',
    );
  });
});
