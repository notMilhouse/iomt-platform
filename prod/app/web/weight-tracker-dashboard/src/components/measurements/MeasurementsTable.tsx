import {
  AlertCircle,
  Cpu,
  History,
  PenLine,
  Plus,
  RefreshCw,
  ShieldCheck,
  Trash2,
} from 'lucide-react';
import type { MeasurementResponse, WeightUnit } from '../../types/api';
import { formatDateTime } from '../../utils/dates';
import { formatWeight } from '../../utils/units';

export interface MeasurementsTableProps {
  measurements: MeasurementResponse[];
  unit: WeightUnit;
  isLoading: boolean;
  error: string | null;
  onRetry: () => void;
  onAddManualClick: () => void;
  onDeleteClick: (measurement: MeasurementResponse) => void;
}

function getSourceBadge(sourceDeviceId: string | null) {
  const source = sourceDeviceId?.trim() || 'manual';
  const isManual = source.toLowerCase() === 'manual';

  return {
    label: source,
    isManual,
    className: isManual
      ? 'bg-slate-100 text-slate-700 ring-slate-200'
      : 'bg-indigo-50 text-indigo-700 ring-indigo-200',
  };
}

function formatMatchConfidence(matchDistance: number | null) {
  if (matchDistance === null || !Number.isFinite(matchDistance)) {
    return null;
  }
  const similarity = Math.max(0, Math.min(1, 1 - matchDistance));
  const percent = Math.round(similarity * 100);
  const badgeClass =
    matchDistance <= 0.3
      ? 'bg-emerald-50 text-emerald-700'
      : matchDistance <= 0.45
        ? 'bg-sky-50 text-sky-700'
        : 'bg-amber-50 text-amber-700';

  return {
    percent,
    distance: matchDistance.toFixed(3),
    badgeClass,
  };
}

export function MeasurementsTable({
  measurements,
  unit,
  isLoading,
  error,
  onRetry,
  onAddManualClick,
  onDeleteClick,
}: MeasurementsTableProps) {
  return (
    <section
      aria-label="Measurement history"
      className="rounded-2xl border border-slate-200 bg-white shadow-sm"
    >
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-100 px-5 py-4">
        <div className="flex items-center gap-2">
          <History className="h-5 w-5 text-indigo-600" aria-hidden="true" />
          <div>
            <h2 className="text-base font-semibold text-slate-900">
              Measurement History
            </h2>
            <p className="text-xs text-slate-500">
              Sorted chronologically by measurement time (newest first)
            </p>
          </div>
        </div>

        <button
          type="button"
          onClick={onAddManualClick}
          className="inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 px-3.5 py-2 text-xs font-medium text-white shadow-sm transition-colors hover:bg-indigo-700 focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2"
        >
          <Plus className="h-3.5 w-3.5" aria-hidden="true" />
          Record Manual Weight
        </button>
      </div>

      {isLoading ? (
        <div className="space-y-3 p-5" aria-busy="true">
          {[0, 1, 2, 3].map((row) => (
            <div
              key={row}
              className="h-11 animate-pulse rounded-xl bg-slate-100"
            />
          ))}
        </div>
      ) : error ? (
        <div
          role="alert"
          className="m-5 flex flex-col items-center justify-center rounded-xl border border-rose-200 bg-rose-50/70 p-6 text-center"
        >
          <AlertCircle className="h-6 w-6 text-rose-500" aria-hidden="true" />
          <p className="mt-2 text-sm font-medium text-rose-900">{error}</p>
          <button
            type="button"
            onClick={onRetry}
            className="mt-3 inline-flex items-center gap-1.5 rounded-lg border border-rose-200 bg-white px-3 py-1.5 text-xs font-medium text-rose-700 hover:bg-rose-50"
          >
            <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
            Retry
          </button>
        </div>
      ) : measurements.length === 0 ? (
        <div className="m-5 flex flex-col items-center justify-center rounded-xl border border-dashed border-slate-300 bg-slate-50/60 px-4 py-10 text-center">
          <History className="h-8 w-8 text-slate-400" aria-hidden="true" />
          <p className="mt-2 text-sm font-medium text-slate-700">
            No measurements recorded yet
          </p>
          <p className="mt-1 max-w-sm text-xs text-slate-500">
            Automated weigh-ins from your connected smart scale will appear here
            in real time, or you can add a manual entry now.
          </p>
          <button
            type="button"
            onClick={onAddManualClick}
            className="mt-4 inline-flex items-center gap-1.5 rounded-xl border border-indigo-200 bg-white px-3.5 py-2 text-xs font-medium text-indigo-700 shadow-sm hover:bg-indigo-50"
          >
            <Plus className="h-3.5 w-3.5" aria-hidden="true" />
            Add First Measurement
          </button>
        </div>
      ) : (
        <div className="overflow-x-auto">
          <table className="min-w-full divide-y divide-slate-200 text-left text-sm">
            <thead className="bg-slate-50/80 text-xs font-semibold uppercase tracking-wider text-slate-500">
              <tr>
                <th scope="col" className="px-5 py-3">
                  Measured At
                </th>
                <th scope="col" className="px-5 py-3">
                  Weight
                </th>
                <th scope="col" className="px-5 py-3">
                  Source
                </th>
                <th scope="col" className="px-5 py-3">
                  Match Confidence
                </th>
                <th scope="col" className="px-5 py-3 text-right">
                  Actions
                </th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100 bg-white">
              {measurements.map((measurement) => {
                const badge = getSourceBadge(measurement.sourceDeviceId);
                const confidence = formatMatchConfidence(
                  measurement.matchDistance,
                );

                return (
                  <tr
                    key={measurement.id}
                    className="transition-colors hover:bg-slate-50/80"
                  >
                    <td
                      className="whitespace-nowrap px-5 py-3.5 text-slate-800"
                      title={`Recorded at ${formatDateTime(measurement.recordedAt)}`}
                    >
                      <span className="font-medium">
                        {formatDateTime(measurement.measuredAt)}
                      </span>
                    </td>
                    <td className="whitespace-nowrap px-5 py-3.5 font-semibold text-slate-900">
                      {formatWeight(measurement.weightKg, unit)}
                    </td>
                    <td className="whitespace-nowrap px-5 py-3.5">
                      <span
                        className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-xs font-medium ring-1 ring-inset ${badge.className}`}
                      >
                        {badge.isManual ? (
                          <PenLine className="h-3 w-3" aria-hidden="true" />
                        ) : (
                          <Cpu className="h-3 w-3" aria-hidden="true" />
                        )}
                        {badge.label}
                      </span>
                    </td>
                    <td className="whitespace-nowrap px-5 py-3.5">
                      {confidence ? (
                        <span
                          title={`Cosine distance: ${confidence.distance}`}
                          className={`inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-xs font-medium ${confidence.badgeClass}`}
                        >
                          <ShieldCheck
                            className="h-3.5 w-3.5"
                            aria-hidden="true"
                          />
                          {confidence.percent}%{' '}
                          <span className="font-mono text-[11px] opacity-80">
                            (d={confidence.distance})
                          </span>
                        </span>
                      ) : (
                        <span className="text-xs text-slate-400">Manual entry</span>
                      )}
                    </td>
                    <td className="whitespace-nowrap px-5 py-3.5 text-right">
                      <button
                        type="button"
                        onClick={() => onDeleteClick(measurement)}
                        aria-label={`Delete measurement from ${formatDateTime(
                          measurement.measuredAt,
                        )}`}
                        className="inline-flex h-8 w-8 items-center justify-center rounded-lg text-slate-400 transition-colors hover:bg-rose-50 hover:text-rose-600 focus:outline-none focus:ring-2 focus:ring-rose-500"
                      >
                        <Trash2 className="h-4 w-4" aria-hidden="true" />
                      </button>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
