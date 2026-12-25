import { STATUS_LABELS } from '../format';
import type { InvoiceStatus } from '../types';

export function StatusBadge({ status }: { status: InvoiceStatus }) {
  return <span className={`badge badge-${status.toLowerCase().replaceAll('_', '-')}`}>{STATUS_LABELS[status]}</span>;
}
