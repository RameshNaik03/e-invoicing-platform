/** Money as in Germany, for example "1.190,00 €". A fixed locale keeps the screen and the tests the same. */
export function money(amount: number | null, currency: string | null): string {
  if (amount === null) {
    return '–';
  }
  if (!currency || !/^[A-Z]{3}$/.test(currency)) {
    return new Intl.NumberFormat('de-DE', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(amount);
  }
  return new Intl.NumberFormat('de-DE', { style: 'currency', currency }).format(amount);
}

/** A moment in time in the user's own time zone, for example "26.12.2026, 01:40". */
export function dateTime(iso: string | null, options: { seconds?: boolean } = {}): string {
  return local(iso, {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    second: options.seconds ? '2-digit' : undefined,
    timeZone: 'Europe/Berlin',
  });
}

/** Only the day of a moment in time, for example "26.12.2026". */
export function day(iso: string | null): string {
  return local(iso, { day: '2-digit', month: '2-digit', year: 'numeric', timeZone: 'Europe/Berlin' });
}

function local(iso: string | null, format: Intl.DateTimeFormatOptions): string {
  if (!iso) {
    return '–';
  }
  const moment = new Date(iso);
  return Number.isNaN(moment.getTime()) ? iso : moment.toLocaleString('de-DE', format);
}

/** A date without a time, such as "2026-12-31". Not a moment in time, so no time zone may shift it. */
export function date(value: string | null): string {
  const parts = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value ?? '');
  return parts ? `${parts[3]}.${parts[2]}.${parts[1]}` : text(value);
}

export function text(value: string | null): string {
  return value === null || value === '' ? '–' : value;
}

/** The letter in a person's circle. The demo users differ only after "demo-". */
export function initial(username: string): string {
  return username.replace(/^demo-/, '').charAt(0).toUpperCase();
}
