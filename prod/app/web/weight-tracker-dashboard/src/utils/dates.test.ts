import { describe, expect, it } from 'vitest';
import {
  formatDateTime,
  formatShortDate,
  fromDateTimeLocalValue,
  toDateTimeLocalValue,
  toTimestampMs,
} from './dates';

describe('dates utilities', () => {
  it('formats valid ISO timestamps cleanly', () => {
    const formatted = formatDateTime('2026-11-28T20:15:30.000Z');
    expect(formatted).not.toBe('Invalid date');
    expect(formatted).toContain('2026');

    const short = formatShortDate('2026-11-28T20:15:30.000Z');
    expect(short).not.toBe('—');
    expect(short.length).toBeGreaterThan(2);
  });

  it('returns safe fallbacks for invalid or missing dates', () => {
    expect(formatDateTime(null)).toBe('Invalid date');
    expect(formatDateTime(undefined)).toBe('Invalid date');
    expect(formatDateTime('not-a-date')).toBe('Invalid date');
    expect(formatShortDate('invalid')).toBe('—');
    expect(toTimestampMs('invalid')).toBe(0);
    expect(fromDateTimeLocalValue('invalid')).toBeNull();
  });

  it('round-trips datetime-local input strings', () => {
    const sample = new Date(2026, 10, 28, 14, 30);
    const localStr = toDateTimeLocalValue(sample);
    expect(localStr).toBe('2026-11-28T14:30');
    const iso = fromDateTimeLocalValue(localStr);
    expect(iso).not.toBeNull();
    expect(new Date(iso!).getTime()).toBe(sample.getTime());
  });
});
