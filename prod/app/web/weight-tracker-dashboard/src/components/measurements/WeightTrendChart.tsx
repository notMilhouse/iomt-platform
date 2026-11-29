import { useMemo, useState } from 'react';
import {
  Area,
  AreaChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { TrendingUp } from 'lucide-react';
import type { MeasurementResponse, WeightUnit } from '../../types/api';
import {
  formatDateTime,
  formatShortDate,
  toTimestampMs,
} from '../../utils/dates';
import { convertWeight, formatWeight } from '../../utils/units';

type TimeRange = '7D' | '30D' | '90D' | 'All';

const TIME_RANGES: { id: TimeRange; label: string; days: number | null }[] = [
  { id: '7D', label: '7D', days: 7 },
  { id: '30D', label: '30D', days: 30 },
  { id: '90D', label: '90D', days: 90 },
  { id: 'All', label: 'All', days: null },
];

interface ChartDatum {
  id: string;
  timestampMs: number;
  label: string;
  measuredAt: string;
  weightKg: number;
  displayWeight: number;
  sourceDeviceId: string;
}

export interface WeightTrendChartProps {
  measurements: MeasurementResponse[];
  unit: WeightUnit;
  isLoading: boolean;
}

interface CustomTooltipProps {
  active?: boolean;
  payload?: Array<{ payload: ChartDatum }>;
  unit: WeightUnit;
}

function ChartTooltip({ active, payload, unit }: CustomTooltipProps) {
  if (!active || !payload || payload.length === 0) {
    return null;
  }
  const point = payload[0].payload;

  return (
    <div className="rounded-xl border border-slate-200 bg-white px-3.5 py-2.5 shadow-lg">
      <p className="text-xs font-medium text-slate-500">
        {formatDateTime(point.measuredAt)}
      </p>
      <p className="mt-1 text-base font-bold text-indigo-700">
        {formatWeight(point.weightKg, unit)}
      </p>
      <p className="mt-0.5 text-[11px] text-slate-500">
        Source:{' '}
        <span className="font-medium text-slate-700">
          {point.sourceDeviceId}
        </span>
      </p>
    </div>
  );
}

export function WeightTrendChart({
  measurements,
  unit,
  isLoading,
}: WeightTrendChartProps) {
  const [range, setRange] = useState<TimeRange>('30D');

  const chartData = useMemo<ChartDatum[]>(() => {
    const selectedRange = TIME_RANGES.find((item) => item.id === range);
    const cutoffMs =
      selectedRange && selectedRange.days !== null
        ? Date.now() - selectedRange.days * 24 * 60 * 60 * 1000
        : null;

    return measurements
      .map((item) => ({
        item,
        timestampMs: toTimestampMs(item.measuredAt),
      }))
      .filter(({ timestampMs }) =>
        cutoffMs === null ? timestampMs > 0 : timestampMs >= cutoffMs,
      )
      .sort((a, b) => a.timestampMs - b.timestampMs)
      .map(({ item, timestampMs }) => ({
        id: item.id,
        timestampMs,
        label: formatShortDate(item.measuredAt),
        measuredAt: item.measuredAt,
        weightKg: item.weightKg,
        displayWeight: convertWeight(item.weightKg, unit),
        sourceDeviceId: item.sourceDeviceId || 'manual',
      }));
  }, [measurements, range, unit]);

  return (
    <section
      aria-label="Weight trend chart"
      className="flex flex-col rounded-2xl border border-slate-200 bg-white p-5 shadow-sm"
    >
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2">
          <TrendingUp className="h-5 w-5 text-indigo-600" aria-hidden="true" />
          <div>
            <h2 className="text-base font-semibold text-slate-900">
              Weight Trend
            </h2>
            <p className="text-xs text-slate-500">
              Chronological history plotted by measurement timestamp ({unit})
            </p>
          </div>
        </div>

        <div
          role="group"
          aria-label="Chart time range"
          className="inline-flex rounded-xl bg-slate-100 p-1"
        >
          {TIME_RANGES.map((option) => (
            <button
              key={option.id}
              type="button"
              onClick={() => setRange(option.id)}
              aria-pressed={range === option.id}
              className={`rounded-lg px-2.5 py-1 text-xs font-semibold transition-colors focus:outline-none focus:ring-2 focus:ring-indigo-500 ${
                range === option.id
                  ? 'bg-white text-indigo-700 shadow-sm'
                  : 'text-slate-600 hover:text-slate-900'
              }`}
            >
              {option.label}
            </button>
          ))}
        </div>
      </div>

      <div className="mt-5 h-72 w-full">
        {isLoading ? (
          <div
            className="h-full w-full animate-pulse rounded-xl bg-slate-100"
            aria-busy="true"
          />
        ) : chartData.length === 0 ? (
          <div className="flex h-full flex-col items-center justify-center rounded-xl border border-dashed border-slate-300 bg-slate-50/60 px-4 text-center">
            <TrendingUp className="h-8 w-8 text-slate-400" aria-hidden="true" />
            <p className="mt-2 text-sm font-medium text-slate-700">
              {measurements.length === 0
                ? 'No weight measurements yet'
                : `No measurements within the selected ${range} range`}
            </p>
            <p className="mt-1 text-xs text-slate-500">
              {measurements.length === 0
                ? 'Step on the connected scale or add a manual entry to begin tracking.'
                : 'Select "All" to view older measurements.'}
            </p>
          </div>
        ) : (
          <ResponsiveContainer width="100%" height="100%" minWidth={0} minHeight={240}>
            <AreaChart
              data={chartData}
              margin={{ top: 10, right: 16, left: 4, bottom: 0 }}
            >
              <defs>
                <linearGradient id="weightAreaFill" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="5%" stopColor="#4f46e5" stopOpacity={0.28} />
                  <stop offset="95%" stopColor="#4f46e5" stopOpacity={0.02} />
                </linearGradient>
              </defs>
              <CartesianGrid
                strokeDasharray="3 3"
                stroke="#e2e8f0"
                vertical={false}
              />
              <XAxis
                dataKey="label"
                tick={{ fontSize: 12, fill: '#64748b' }}
                tickLine={false}
                axisLine={{ stroke: '#cbd5e1' }}
                minTickGap={24}
              />
              <YAxis
                domain={['auto', 'auto']}
                tick={{ fontSize: 12, fill: '#64748b' }}
                tickLine={false}
                axisLine={false}
                width={unit === 'g' ? 76 : 56}
                tickFormatter={(value: number) =>
                  unit === 'g'
                    ? `${Math.round(value).toLocaleString('en-US')}`
                    : `${Number(value).toFixed(1)}`
                }
              />
              <Tooltip content={<ChartTooltip unit={unit} />} />
              <Area
                type="monotone"
                dataKey="displayWeight"
                stroke="#4f46e5"
                strokeWidth={2.5}
                fill="url(#weightAreaFill)"
                activeDot={{
                  r: 5,
                  fill: '#4f46e5',
                  stroke: '#ffffff',
                  strokeWidth: 2,
                }}
              />
            </AreaChart>
          </ResponsiveContainer>
        )}
      </div>
    </section>
  );
}
