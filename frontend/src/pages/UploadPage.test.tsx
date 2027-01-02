import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { api, ApiError } from '../api';
import { draft, invoice } from '../testData';
import { UploadPage } from './UploadPage';

const PLAIN_PDF_ERROR = new ApiError(
  400,
  'This PDF contains no ZUGFeRD, Factur-X or XRechnung invoice XML (an attachment named factur-x.xml, ...).',
  'PDF_WITHOUT_INVOICE_DATA',
);

beforeEach(() => {
  window.location.hash = '#/upload';
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

async function uploadPdf() {
  const file = new File(['%PDF-1.7'], 'plain.pdf', { type: 'application/pdf' });
  await userEvent.upload(screen.getByLabelText('File'), file);
  await userEvent.click(screen.getByRole('button', { name: 'Upload' }));
  return file;
}

describe('UploadPage', () => {
  it('offers to read a plain PDF with AI, and sends it only after a click', async () => {
    vi.spyOn(api, 'upload').mockRejectedValue(PLAIN_PDF_ERROR);
    const createDraft = vi.spyOn(api, 'createDraft').mockResolvedValue(draft());
    render(<UploadPage aiEnabled={true} />);

    const file = await uploadPdf();

    expect(await screen.findByText("This sends the PDF to Anthropic's Claude API. It usually takes less than a minute.")).toBeTruthy();
    expect(createDraft).not.toHaveBeenCalled();

    await userEvent.click(screen.getByRole('button', { name: 'Read with AI' }));

    expect(createDraft).toHaveBeenCalledWith(file);
    expect(window.location.hash).toBe('#/drafts/99999999-8888-7777-6666-555555555555');
  });

  it('does not offer AI when it is switched off', async () => {
    vi.spyOn(api, 'upload').mockRejectedValue(PLAIN_PDF_ERROR);
    render(<UploadPage aiEnabled={false} />);

    await uploadPdf();

    expect((await screen.findByRole('alert')).textContent).toContain('This PDF contains no ZUGFeRD');
    expect(screen.queryByRole('button', { name: 'Read with AI' })).toBeNull();
  });

  it('does not offer AI for other upload errors', async () => {
    vi.spyOn(api, 'upload').mockRejectedValue(new ApiError(400, 'The PDF file is damaged or cannot be read.'));
    render(<UploadPage aiEnabled={true} />);

    await uploadPdf();

    expect((await screen.findByRole('alert')).textContent).toBe('The PDF file is damaged or cannot be read.');
    expect(screen.queryByRole('button', { name: 'Read with AI' })).toBeNull();
  });

  it('takes a dropped file, but only one, and uploads it after a click', async () => {
    const upload = vi.spyOn(api, 'upload').mockResolvedValue(invoice());
    render(<UploadPage aiEnabled={false} />);
    const file = new File(['<Invoice/>'], 'dropped.xml', { type: 'text/xml' });
    const area = screen.getByTestId('drop-area');

    fireEvent.drop(area, { dataTransfer: { files: [file, file] } });
    expect(screen.getByRole('alert').textContent).toBe('Drop one file at a time.');

    fireEvent.drop(area, { dataTransfer: { files: [file] } });
    expect(screen.getByText('dropped.xml')).toBeTruthy();
    expect(upload).not.toHaveBeenCalled();
    await userEvent.click(screen.getByRole('button', { name: 'Upload' }));

    expect(upload).toHaveBeenCalledWith(file);
  });
});
