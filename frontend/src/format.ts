import type { InvoiceStatus } from './types';

/** Money with its currency, for example "€1,190.00". A fixed locale keeps the screen and the tests the same. */
export function money(amount: number | null, currency: string | null): string {
  if (amount === null) {
    return '–';
  }
  if (!currency || !/^[A-Z]{3}$/.test(currency)) {
    return amount.toFixed(2);
  }
  return new Intl.NumberFormat('en-GB', { style: 'currency', currency }).format(amount);
}

/** A moment in time, shown in the user's own time zone. */
export function dateTime(iso: string | null): string {
  if (!iso) {
    return '–';
  }
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? iso : date.toLocaleString('en-GB');
}

export function text(value: string | null): string {
  return value === null || value === '' ? '–' : value;
}

export const STATUS_LABELS: Record<InvoiceStatus, string> = {
  READY_FOR_APPROVAL: 'Ready for approval',
  NEEDS_REVIEW: 'Needs review',
  APPROVED: 'Approved',
  REJECTED: 'Rejected',
};
