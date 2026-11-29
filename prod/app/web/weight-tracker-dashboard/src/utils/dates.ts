const dateTimeFormatter = new Intl.DateTimeFormat('en-US', {
  year: 'numeric',
  month: 'short',
  day: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
});

const shortDateFormatter = new Intl.DateTimeFormat('en-US', {
  month: 'short',
  day: 'numeric',
});

const shortDateWithYearFormatter = new Intl.DateTimeFormat('en-US', {
  month: 'short',
  day: 'numeric',
  year: 'numeric',
});

function parseDate(value: string | Date | null | undefined): Date | null {
  if (!value) {
    return null;
  }
  const date = value instanceof Date ? value : new Date(value);
  return Number.isNaN(date.getTime()) ? null : date;
}

export function formatDateTime(value: string | Date | null | undefined): string {
  const date = parseDate(value);
  if (!date) {
    return 'Invalid date';
  }
  return dateTimeFormatter.format(date);
}

export function formatShortDate(
  value: string | Date | null | undefined,
  includeYear = false,
): string {
  const date = parseDate(value);
  if (!date) {
    return '—';
  }
  return includeYear
    ? shortDateWithYearFormatter.format(date)
    : shortDateFormatter.format(date);
}

export function toDateTimeLocalValue(date: Date = new Date()): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  const year = date.getFullYear();
  const month = pad(date.getMonth() + 1);
  const day = pad(date.getDate());
  const hours = pad(date.getHours());
  const minutes = pad(date.getMinutes());
  return `${year}-${month}-${day}T${hours}:${minutes}`;
}

export function fromDateTimeLocalValue(value: string): string | null {
  const date = parseDate(value);
  return date ? date.toISOString() : null;
}

export function toTimestampMs(value: string | null | undefined): number {
  const date = parseDate(value);
  return date ? date.getTime() : 0;
}
