import { useMemo, useState, type FormEvent } from 'react';
import {
  Area,
  AreaChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import {
  Activity,
  AlertCircle,
  Plus,
  RefreshCw,
  Trash2,
  X,
} from 'lucide-react';
import { formatApiErrorMessage } from '../../api/client';
import type {
  CreateHealthMetricRequest,
  HealthMetricResponse,
  ProfileResponse,
} from '../../types/api';
import {
  formatDateTime,
  formatShortDate,
  fromDateTimeLocalValue,
  toDateTimeLocalValue,
  toTimestampMs,
} from '../../utils/dates';

export type HealthMetricType =
  | 'BMI'
  | 'BODY_FAT_PCT'
  | 'BP_SYS_MMHG'
  | 'BP_DIA_MMHG'
  | 'GLUCOSE_MG_DL'
  | 'SPO2_PCT'
  | 'TEMP_C';

export interface MetricDefinition {
  type: HealthMetricType;
  label: string;
  unit: string;
  min: number;
  max: number;
  step: number;
  placeholder: string;
}

export const HEALTH_METRIC_DEFINITIONS: MetricDefinition[] = [
  {
    type: 'BMI',
    label: 'BMI',
    unit: 'kg/m²',
    min: 5,
    max: 100,
    step: 0.1,
    placeholder: '22.4',
  },
  {
    type: 'BODY_FAT_PCT',
    label: 'Body Fat',
    unit: '%',
    min: 1,
    max: 80,
    step: 0.1,
    placeholder: '18.5',
  },
  {
    type: 'BP_SYS_MMHG',
    label: 'Systolic BP',
    unit: 'mmHg',
    min: 50,
    max: 300,
    step: 1,
    placeholder: '120',
  },
  {
    type: 'BP_DIA_MMHG',
    label: 'Diastolic BP',
    unit: 'mmHg',
    min: 30,
    max: 200,
    step: 1,
    placeholder: '80',
  },
  {
    type: 'GLUCOSE_MG_DL',
    label: 'Blood Glucose',
    unit: 'mg/dL',
    min: 20,
    max: 600,
    step: 1,
    placeholder: '95',
  },
  {
    type: 'SPO2_PCT',
    label: 'SpO₂',
    unit: '%',
    min: 50,
    max: 100,
    step: 0.5,
    placeholder: '98',
  },
  {
    type: 'TEMP_C',
    label: 'Temperature',
    unit: '°C',
    min: 30,
    max: 45,
    step: 0.1,
    placeholder: '36.6',
  },
];

export interface HealthMetricsSectionProps {
  profile: ProfileResponse;
  metrics: HealthMetricResponse[];
  selectedMetricType: HealthMetricType;
  onSelectMetricType: (metricType: HealthMetricType) => void;
  isLoading: boolean;
  error: string | null;
  onRetry: () => void;
  onRecordMetric: (payload: CreateHealthMetricRequest) => Promise<void>;
  onDeleteMetric: (metricId: string) => Promise<void>;
}

interface MetricChartDatum {
  id: string;
  label: string;
  measuredAt: string;
  value: number;
  unit: string;
  sourceDeviceId: string;
}

interface MetricTooltipProps {
  active?: boolean;
  payload?: Array<{ payload: MetricChartDatum }>;
}

function MetricTooltip({ active, payload }: MetricTooltipProps) {
  if (!active || !payload || payload.length === 0) {
    return null;
  }
  const point = payload[0].payload;
  return (
    <div className="rounded-xl border border-slate-200 bg-white px-3 py-2 shadow-lg">
      <p className="text-[11px] font-medium text-slate-500">
        {formatDateTime(point.measuredAt)}
      </p>
      <p className="mt-0.5 text-sm font-bold text-teal-700">
        {point.value} {point.unit}
      </p>
      <p className="text-[11px] text-slate-500">
        Source: <span className="font-medium">{point.sourceDeviceId}</span>
      </p>
    </div>
  );
}

export function HealthMetricsSection({
  profile,
  metrics,
  selectedMetricType,
  onSelectMetricType,
  isLoading,
  error,
  onRetry,
  onRecordMetric,
  onDeleteMetric,
}: HealthMetricsSectionProps) {
  const [isFormOpen, setIsFormOpen] = useState(false);
  const [valueInput, setValueInput] = useState('');
  const [measuredAtInput, setMeasuredAtInput] = useState(() =>
    toDateTimeLocalValue(),
  );
  const [formError, setFormError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [deletingIds, setDeletingIds] = useState<Record<string, boolean>>({});

  const activeDef = useMemo(
    () =>
      HEALTH_METRIC_DEFINITIONS.find((d) => d.type === selectedMetricType) ??
      HEALTH_METRIC_DEFINITIONS[0],
    [selectedMetricType],
  );

  const chartData = useMemo<MetricChartDatum[]>(() => {
    return [...metrics]
      .sort((a, b) => toTimestampMs(a.measuredAt) - toTimestampMs(b.measuredAt))
      .map((item) => ({
        id: item.id,
        label: formatShortDate(item.measuredAt),
        measuredAt: item.measuredAt,
        value: item.value,
        unit: item.unit || activeDef.unit,
        sourceDeviceId: item.sourceDeviceId || 'manual',
      }));
  }, [metrics, activeDef.unit]);

  const latestMetric = metrics[0] ?? null;

  const handleOpenForm = () => {
    setIsFormOpen(true);
    setValueInput('');
    setMeasuredAtInput(toDateTimeLocalValue());
    setFormError(null);
  };

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setFormError(null);

    const parsedValue = Number(valueInput);
    if (!valueInput.trim() || !Number.isFinite(parsedValue)) {
      setFormError(`Please enter a valid numeric value for ${activeDef.label}.`);
      return;
    }
    if (parsedValue < activeDef.min || parsedValue > activeDef.max) {
      setFormError(
        `${activeDef.label} must be between ${activeDef.min} and ${activeDef.max} ${activeDef.unit}.`,
      );
      return;
    }

    const isoTimestamp = fromDateTimeLocalValue(measuredAtInput);
    if (!isoTimestamp) {
      setFormError('Please provide a valid measurement timestamp.');
      return;
    }

    setIsSubmitting(true);
    try {
      await onRecordMetric({
        profileId: profile.id,
        metricType: activeDef.type,
        value: parsedValue,
        unit: activeDef.unit,
        measuredAt: isoTimestamp,
      });
      setValueInput('');
      setIsFormOpen(false);
    } catch (err) {
      setFormError(
        formatApiErrorMessage(err, 'Failed to record health metric.'),
      );
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleDelete = async (metricId: string) => {
    setDeletingIds((prev) => ({ ...prev, [metricId]: true }));
    try {
      await onDeleteMetric(metricId);
    } finally {
      setDeletingIds((prev) => {
        const next = { ...prev };
        delete next[metricId];
        return next;
      });
    }
  };

  return (
    <section
      aria-label="Health Metrics (IoMT)"
      className="rounded-2xl border border-slate-200 bg-white shadow-sm"
    >
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-100 px-5 py-4">
        <div className="flex items-center gap-2.5">
          <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-teal-50 text-teal-600">
            <Activity className="h-5 w-5" aria-hidden="true" />
          </div>
          <div>
            <h2 className="text-base font-semibold text-slate-900">
              Health Metrics (IoMT)
            </h2>
            <p className="text-xs text-slate-500">
              Multi-sensor telemetry and manual clinical logs for {profile.name}
            </p>
          </div>
        </div>

        <button
          type="button"
          onClick={() =>
            isFormOpen ? setIsFormOpen(false) : handleOpenForm()
          }
          className="inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 px-3.5 py-2 text-xs font-medium text-white shadow-sm transition-colors hover:bg-indigo-700 focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2"
        >
          {isFormOpen ? (
            <>
              <X className="h-3.5 w-3.5" aria-hidden="true" />
              Close Form
            </>
          ) : (
            <>
              <Plus className="h-3.5 w-3.5" aria-hidden="true" />
              Log {activeDef.label}
            </>
          )}
        </button>
      </div>

      <div className="space-y-5 p-5">
        <div
          role="group"
          aria-label="Select health metric type"
          className="flex flex-wrap gap-2"
        >
          {HEALTH_METRIC_DEFINITIONS.map((def) => {
            const isSelected = def.type === selectedMetricType;
            return (
              <button
                key={def.type}
                type="button"
                aria-pressed={isSelected}
                onClick={() => {
                  onSelectMetricType(def.type);
                  setFormError(null);
                }}
                className={`rounded-xl border px-3 py-1.5 text-xs font-semibold transition-colors focus:outline-none focus:ring-2 focus:ring-indigo-500 ${
                  isSelected
                    ? 'border-indigo-600 bg-indigo-600 text-white shadow-sm'
                    : 'border-slate-200 bg-slate-50 text-slate-700 hover:border-slate-300 hover:bg-white'
                }`}
              >
                {def.label}
                <span
                  className={`ml-1.5 text-[11px] font-normal ${
                    isSelected ? 'text-indigo-100' : 'text-slate-400'
                  }`}
                >
                  ({def.unit})
                </span>
              </button>
            );
          })}
        </div>

        {isFormOpen && (
          <form
            onSubmit={(e) => void handleSubmit(e)}
            className="rounded-xl border border-indigo-100 bg-indigo-50/40 p-4"
            noValidate
          >
            <div className="flex flex-wrap items-end gap-3">
              <div className="min-w-[160px] flex-1">
                <label
                  htmlFor="iomt-metric-value"
                  className="block text-xs font-semibold text-slate-700"
                >
                  {activeDef.label} ({activeDef.unit})
                </label>
                <input
                  id="iomt-metric-value"
                  type="number"
                  step={activeDef.step}
                  min={activeDef.min}
                  max={activeDef.max}
                  value={valueInput}
                  onChange={(e) => setValueInput(e.target.value)}
                  placeholder={activeDef.placeholder}
                  className="mt-1 w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
                />
              </div>

              <div className="min-w-[200px] flex-1">
                <label
                  htmlFor="iomt-metric-time"
                  className="block text-xs font-semibold text-slate-700"
                >
                  Measured at
                </label>
                <input
                  id="iomt-metric-time"
                  type="datetime-local"
                  value={measuredAtInput}
                  onChange={(e) => setMeasuredAtInput(e.target.value)}
                  className="mt-1 w-full rounded-xl border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
                />
              </div>

              <button
                type="submit"
                disabled={isSubmitting}
                className="inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-indigo-700 focus:outline-none focus:ring-2 focus:ring-indigo-500 disabled:opacity-50"
              >
                {isSubmitting ? 'Saving...' : 'Save Metric'}
              </button>
            </div>

            {formError && (
              <p
                role="alert"
                className="mt-2.5 flex items-center gap-1.5 text-xs font-medium text-rose-700"
              >
                <AlertCircle className="h-3.5 w-3.5 shrink-0" />
                {formError}
              </p>
            )}
          </form>
        )}

        {isLoading ? (
          <div className="space-y-3" aria-busy="true">
            <div className="h-44 animate-pulse rounded-xl bg-slate-100" />
            <div className="h-12 animate-pulse rounded-xl bg-slate-100" />
          </div>
        ) : error ? (
          <div
            role="alert"
            className="flex flex-col items-center justify-center rounded-xl border border-rose-200 bg-rose-50/70 p-6 text-center"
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
        ) : metrics.length === 0 ? (
          <div className="flex flex-col items-center justify-center rounded-xl border border-dashed border-slate-300 bg-slate-50/60 px-4 py-10 text-center">
            <Activity className="h-7 w-7 text-slate-400" aria-hidden="true" />
            <p className="mt-2 text-sm font-medium text-slate-700">
              No {activeDef.label} readings recorded yet
            </p>
            <p className="mt-1 text-xs text-slate-500">
              Connect an IoMT module or log a manual {activeDef.label} entry to
              start tracking trends.
            </p>
          </div>
        ) : (
          <div className="grid grid-cols-1 gap-5 lg:grid-cols-5">
            <div className="rounded-xl border border-slate-100 bg-slate-50/60 p-4 lg:col-span-3">
              <div className="mb-3 flex items-baseline justify-between">
                <span className="text-xs font-semibold uppercase tracking-wide text-slate-500">
                  {activeDef.label} Trend
                </span>
                {latestMetric && (
                  <span className="text-sm font-bold text-teal-700">
                    Latest: {latestMetric.value}{' '}
                    {latestMetric.unit || activeDef.unit}
                  </span>
                )}
              </div>

              <div className="h-48 w-full">
                <ResponsiveContainer
                  width="100%"
                  height="100%"
                  minWidth={0}
                  minHeight={180}
                >
                  <AreaChart
                    data={chartData}
                    margin={{ top: 8, right: 12, left: 0, bottom: 0 }}
                  >
                    <defs>
                      <linearGradient
                        id="healthMetricFill"
                        x1="0"
                        y1="0"
                        x2="0"
                        y2="1"
                      >
                        <stop
                          offset="5%"
                          stopColor="#0d9488"
                          stopOpacity={0.28}
                        />
                        <stop
                          offset="95%"
                          stopColor="#0d9488"
                          stopOpacity={0.02}
                        />
                      </linearGradient>
                    </defs>
                    <CartesianGrid
                      strokeDasharray="3 3"
                      stroke="#e2e8f0"
                      vertical={false}
                    />
                    <XAxis
                      dataKey="label"
                      tick={{ fontSize: 11, fill: '#64748b' }}
                      tickLine={false}
                      axisLine={{ stroke: '#cbd5e1' }}
                    />
                    <YAxis
                      domain={['auto', 'auto']}
                      tick={{ fontSize: 11, fill: '#64748b' }}
                      tickLine={false}
                      axisLine={false}
                      width={44}
                    />
                    <Tooltip content={<MetricTooltip />} />
                    <Area
                      type="monotone"
                      dataKey="value"
                      stroke="#0d9488"
                      strokeWidth={2}
                      fill="url(#healthMetricFill)"
                      activeDot={{
                        r: 4,
                        fill: '#0d9488',
                        stroke: '#ffffff',
                        strokeWidth: 2,
                      }}
                    />
                  </AreaChart>
                </ResponsiveContainer>
              </div>
            </div>

            <div className="overflow-hidden rounded-xl border border-slate-200 lg:col-span-2">
              <div className="border-b border-slate-100 bg-slate-50 px-3.5 py-2 text-xs font-semibold text-slate-600">
                Recent {activeDef.label} Logs ({metrics.length})
              </div>
              <ul className="max-h-56 divide-y divide-slate-100 overflow-y-auto">
                {metrics.map((item) => {
                  const isDeleting = Boolean(deletingIds[item.id]);
                  return (
                    <li
                      key={item.id}
                      className="flex items-center justify-between gap-2 px-3.5 py-2.5 text-xs"
                    >
                      <div className="min-w-0">
                        <p className="font-semibold text-slate-900">
                          {item.value} {item.unit || activeDef.unit}
                        </p>
                        <p className="truncate text-[11px] text-slate-500">
                          {formatDateTime(item.measuredAt)} &middot;{' '}
                          {item.sourceDeviceId || 'manual'}
                        </p>
                      </div>
                      <button
                        type="button"
                        disabled={isDeleting}
                        onClick={() => void handleDelete(item.id)}
                        aria-label={`Delete ${activeDef.label} metric`}
                        className="inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-lg text-slate-400 transition-colors hover:bg-rose-50 hover:text-rose-600 focus:outline-none focus:ring-2 focus:ring-rose-500 disabled:opacity-50"
                      >
                        <Trash2 className="h-3.5 w-3.5" />
                      </button>
                    </li>
                  );
                })}
              </ul>
            </div>
          </div>
        )}
      </div>
    </section>
  );
}
