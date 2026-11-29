import { useMemo } from 'react';
import {
  Activity,
  ArrowDownRight,
  ArrowUpRight,
  BarChart3,
  Minus,
  Scale,
} from 'lucide-react';
import type { MeasurementResponse, WeightUnit } from '../../types/api';
import { formatDateTime } from '../../utils/dates';
import { formatWeight, formatWeightDelta } from '../../utils/units';

export interface KpiSummaryCardsProps {
  measurements: MeasurementResponse[];
  unit: WeightUnit;
  isLoading: boolean;
}

export function KpiSummaryCards({
  measurements,
  unit,
  isLoading,
}: KpiSummaryCardsProps) {
  const stats = useMemo(() => {
    if (measurements.length === 0) {
      return null;
    }

    // Measurements arrive sorted by measuredAt DESC.
    const latest = measurements[0];
    const previous = measurements.length > 1 ? measurements[1] : null;
    const deltaKg = previous ? latest.weightKg - previous.weightKg : null;

    let sum = 0;
    let min = Number.POSITIVE_INFINITY;
    let max = Number.NEGATIVE_INFINITY;

    for (const item of measurements) {
      sum += item.weightKg;
      if (item.weightKg < min) min = item.weightKg;
      if (item.weightKg > max) max = item.weightKg;
    }

    return {
      latest,
      deltaKg,
      averageKg: sum / measurements.length,
      minKg: min,
      maxKg: max,
      count: measurements.length,
    };
  }, [measurements]);

  if (isLoading) {
    return (
      <section
        aria-label="Weight summary metrics"
        aria-busy="true"
        className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4"
      >
        {[0, 1, 2, 3].map((idx) => (
          <div
            key={idx}
            className="h-28 animate-pulse rounded-2xl border border-slate-200 bg-white p-5"
          />
        ))}
      </section>
    );
  }

  const deltaToneClass =
    stats?.deltaKg === null || stats?.deltaKg === undefined
      ? 'text-slate-500 bg-slate-100'
      : stats.deltaKg > 0.005
        ? 'text-amber-700 bg-amber-50'
        : stats.deltaKg < -0.005
          ? 'text-emerald-700 bg-emerald-50'
          : 'text-slate-600 bg-slate-100';

  const DeltaIcon =
    stats?.deltaKg === null || stats?.deltaKg === undefined
      ? Minus
      : stats.deltaKg > 0.005
        ? ArrowUpRight
        : stats.deltaKg < -0.005
          ? ArrowDownRight
          : Minus;

  return (
    <section
      aria-label="Weight summary metrics"
      className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4"
    >
      <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
        <div className="flex items-center justify-between">
          <p className="text-xs font-semibold uppercase tracking-wider text-slate-500">
            Latest Weight
          </p>
          <span className="flex h-8 w-8 items-center justify-center rounded-lg bg-indigo-50 text-indigo-600">
            <Scale className="h-4 w-4" aria-hidden="true" />
          </span>
        </div>
        <p className="mt-3 text-2xl font-bold tracking-tight text-slate-900">
          {stats ? formatWeight(stats.latest.weightKg, unit) : '—'}
        </p>
        <p className="mt-1 truncate text-xs text-slate-500">
          {stats
            ? formatDateTime(stats.latest.measuredAt)
            : 'No measurements recorded'}
        </p>
      </div>

      <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
        <div className="flex items-center justify-between">
          <p className="text-xs font-semibold uppercase tracking-wider text-slate-500">
            Change vs Previous
          </p>
          <span
            className={`flex h-8 w-8 items-center justify-center rounded-lg ${deltaToneClass}`}
          >
            <DeltaIcon className="h-4 w-4" aria-hidden="true" />
          </span>
        </div>
        <p className="mt-3 text-2xl font-bold tracking-tight text-slate-900">
          {stats && stats.deltaKg !== null
            ? formatWeightDelta(stats.deltaKg, unit)
            : '—'}
        </p>
        <p className="mt-1 text-xs text-slate-500">
          {stats && stats.deltaKg !== null
            ? 'Compared to prior weigh-in'
            : 'Requires at least 2 weigh-ins'}
        </p>
      </div>

      <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
        <div className="flex items-center justify-between">
          <p className="text-xs font-semibold uppercase tracking-wider text-slate-500">
            Period Average
          </p>
          <span className="flex h-8 w-8 items-center justify-center rounded-lg bg-sky-50 text-sky-600">
            <BarChart3 className="h-4 w-4" aria-hidden="true" />
          </span>
        </div>
        <p className="mt-3 text-2xl font-bold tracking-tight text-slate-900">
          {stats ? formatWeight(stats.averageKg, unit) : '—'}
        </p>
        <p className="mt-1 text-xs text-slate-500">
          {stats
            ? `Across ${stats.count} ${stats.count === 1 ? 'weigh-in' : 'weigh-ins'}`
            : 'No data available'}
        </p>
      </div>

      <div className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
        <div className="flex items-center justify-between">
          <p className="text-xs font-semibold uppercase tracking-wider text-slate-500">
            Min / Max Range
          </p>
          <span className="flex h-8 w-8 items-center justify-center rounded-lg bg-violet-50 text-violet-600">
            <Activity className="h-4 w-4" aria-hidden="true" />
          </span>
        </div>
        <p className="mt-3 text-xl font-bold tracking-tight text-slate-900">
          {stats
            ? `${formatWeight(stats.minKg, unit)} – ${formatWeight(stats.maxKg, unit)}`
            : '—'}
        </p>
        <p className="mt-1 text-xs text-slate-500">
          {stats
            ? `Spread: ${formatWeight(stats.maxKg - stats.minKg, unit)}`
            : 'No data available'}
        </p>
      </div>
    </section>
  );
}
