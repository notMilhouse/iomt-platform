import type { WeightUnit } from '../types/api';

const UNIT_STORAGE_KEY = 'smart_scale_weight_unit';

/**
 * Converts a weight in kilograms to the target display unit without floating-point drift.
 */
export function convertWeight(weightKg: number, unit: WeightUnit): number {
  if (!Number.isFinite(weightKg)) {
    return 0;
  }
  if (unit === 'g') {
    return Math.round(weightKg * 1000);
  }
  return Math.round(weightKg * 100) / 100;
}

/**
 * Formats a weight value in kilograms as either "78.65 kg" or "78,650 g".
 */
export function formatWeight(weightKg: number, unit: WeightUnit): string {
  if (!Number.isFinite(weightKg)) {
    return unit === 'g' ? '-- g' : '-- kg';
  }
  if (unit === 'g') {
    const grams = Math.round(weightKg * 1000);
    return `${grams.toLocaleString('en-US')} g`;
  }
  return `${weightKg.toFixed(2)} kg`;
}

/**
 * Formats a signed weight delta (e.g. "+0.45 kg", "-250 g", "0.00 kg").
 */
export function formatWeightDelta(deltaKg: number, unit: WeightUnit): string {
  if (!Number.isFinite(deltaKg)) {
    return unit === 'g' ? '0 g' : '0.00 kg';
  }
  if (unit === 'g') {
    const grams = Math.round(deltaKg * 1000);
    if (grams === 0) {
      return '0 g';
    }
    const sign = grams > 0 ? '+' : '-';
    return `${sign}${Math.abs(grams).toLocaleString('en-US')} g`;
  }
  const rounded = Math.round(deltaKg * 100) / 100;
  if (rounded === 0) {
    return '0.00 kg';
  }
  const sign = rounded > 0 ? '+' : '-';
  return `${sign}${Math.abs(rounded).toFixed(2)} kg`;
}

/**
 * Converts a user-entered weight value from the selected unit back into kilograms rounded to 2 decimals.
 */
export function toKilograms(value: number, unit: WeightUnit): number {
  const kg = unit === 'g' ? value / 1000 : value;
  return Math.round(kg * 100) / 100;
}

export function loadSavedUnit(): WeightUnit {
  try {
    const saved = window.localStorage.getItem(UNIT_STORAGE_KEY);
    return saved === 'g' ? 'g' : 'kg';
  } catch {
    return 'kg';
  }
}

export function saveUnit(unit: WeightUnit): void {
  try {
    window.localStorage.setItem(UNIT_STORAGE_KEY, unit);
  } catch {
    // Ignore storage errors in restricted browsing contexts.
  }
}
