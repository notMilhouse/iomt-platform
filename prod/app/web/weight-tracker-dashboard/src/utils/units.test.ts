import { beforeEach, describe, expect, it } from 'vitest';
import {
  convertWeight,
  formatWeight,
  formatWeightDelta,
  loadSavedUnit,
  saveUnit,
  toKilograms,
} from './units';

describe('units utilities', () => {
  beforeEach(() => {
    window.localStorage.clear();
  });

  it('formats kilograms with two decimal places', () => {
    expect(formatWeight(78.65, 'kg')).toBe('78.65 kg');
    expect(formatWeight(70, 'kg')).toBe('70.00 kg');
    expect(formatWeight(0.1 + 0.2, 'kg')).toBe('0.30 kg');
  });

  it('formats grams as precision-safe rounded integers with separators', () => {
    expect(formatWeight(78.65, 'g')).toBe('78,650 g');
    expect(formatWeight(78.654, 'g')).toBe('78,654 g');
    expect(formatWeight(0.1 + 0.2, 'g')).toBe('300 g');
  });

  it('handles non-finite weights gracefully', () => {
    expect(formatWeight(Number.NaN, 'kg')).toBe('-- kg');
    expect(formatWeight(Number.POSITIVE_INFINITY, 'g')).toBe('-- g');
  });

  it('formats signed weight deltas in kg and g', () => {
    expect(formatWeightDelta(0.45, 'kg')).toBe('+0.45 kg');
    expect(formatWeightDelta(-0.25, 'kg')).toBe('-0.25 kg');
    expect(formatWeightDelta(0, 'kg')).toBe('0.00 kg');
    expect(formatWeightDelta(0.45, 'g')).toBe('+450 g');
    expect(formatWeightDelta(-1.25, 'g')).toBe('-1,250 g');
    expect(formatWeightDelta(0, 'g')).toBe('0 g');
  });

  it('converts weights cleanly for charts and manual entry', () => {
    expect(convertWeight(78.65, 'kg')).toBe(78.65);
    expect(convertWeight(78.65, 'g')).toBe(78650);
    expect(toKilograms(78650, 'g')).toBe(78.65);
    expect(toKilograms(78.654, 'kg')).toBe(78.65);
  });

  it('persists unit preference in localStorage and defaults to kg', () => {
    expect(loadSavedUnit()).toBe('kg');
    saveUnit('g');
    expect(loadSavedUnit()).toBe('g');
    saveUnit('kg');
    expect(loadSavedUnit()).toBe('kg');
  });
});
