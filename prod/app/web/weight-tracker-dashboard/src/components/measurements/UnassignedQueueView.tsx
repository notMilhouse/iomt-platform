import { useState } from 'react';
import {
  AlertCircle,
  CheckCircle2,
  Clock,
  Cpu,
  Inbox,
  RefreshCw,
  Trash2,
  UserCheck,
} from 'lucide-react';
import type {
  ProfileResponse,
  UnassignedMeasurementResponse,
  WeightUnit,
} from '../../types/api';
import { formatDateTime } from '../../utils/dates';
import { formatWeight } from '../../utils/units';

export interface UnassignedQueueViewProps {
  items: UnassignedMeasurementResponse[];
  profiles: ProfileResponse[];
  unit: WeightUnit;
  isLoading: boolean;
  error: string | null;
  onRetry: () => void;
  onClaim: (id: string, profileId: string) => Promise<void>;
  onDiscard: (id: string) => Promise<void>;
}

export function UnassignedQueueView({
  items,
  profiles,
  unit,
  isLoading,
  error,
  onRetry,
  onClaim,
  onDiscard,
}: UnassignedQueueViewProps) {
  const [selectedProfileById, setSelectedProfileById] = useState<
    Record<string, string>
  >({});
  const [busyIds, setBusyIds] = useState<Record<string, boolean>>({});

  const resolveSelectedProfileId = (
    item: UnassignedMeasurementResponse,
  ): string => {
    const explicit = selectedProfileById[item.id];
    if (explicit && profiles.some((p) => p.id === explicit)) {
      return explicit;
    }
    if (
      item.candidateProfileId &&
      profiles.some((p) => p.id === item.candidateProfileId)
    ) {
      return item.candidateProfileId;
    }
    return profiles[0]?.id ?? '';
  };

  const handleClaim = async (item: UnassignedMeasurementResponse) => {
    const targetProfileId = resolveSelectedProfileId(item);
    if (!targetProfileId) {
      return;
    }
    setBusyIds((prev) => ({ ...prev, [item.id]: true }));
    try {
      await onClaim(item.id, targetProfileId);
    } finally {
      setBusyIds((prev) => {
        const next = { ...prev };
        delete next[item.id];
        return next;
      });
    }
  };

  const handleDiscard = async (id: string) => {
    setBusyIds((prev) => ({ ...prev, [id]: true }));
    try {
      await onDiscard(id);
    } finally {
      setBusyIds((prev) => {
        const next = { ...prev };
        delete next[id];
        return next;
      });
    }
  };

  return (
    <section
      aria-label="Unassigned measurements queue"
      className="rounded-2xl border border-slate-200 bg-white shadow-sm"
    >
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-100 px-5 py-4">
        <div className="flex items-center gap-2.5">
          <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-amber-50 text-amber-600">
            <Inbox className="h-5 w-5" aria-hidden="true" />
          </div>
          <div>
            <div className="flex items-center gap-2">
              <h2 className="text-base font-semibold text-slate-900">
                Unassigned Readings
              </h2>
              {items.length > 0 && (
                <span className="inline-flex items-center rounded-full bg-amber-100 px-2 py-0.5 text-xs font-semibold text-amber-800">
                  {items.length} pending
                </span>
              )}
            </div>
            <p className="text-xs text-slate-500">
              Weigh-ins that could not be matched automatically. Claim to a
              household profile or discard.
            </p>
          </div>
        </div>

        <button
          type="button"
          onClick={onRetry}
          disabled={isLoading}
          className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 shadow-sm transition-colors hover:bg-slate-50 focus:outline-none focus:ring-2 focus:ring-indigo-500 disabled:opacity-50"
        >
          <RefreshCw
            className={`h-3.5 w-3.5 ${isLoading ? 'animate-spin' : ''}`}
            aria-hidden="true"
          />
          Refresh
        </button>
      </div>

      {isLoading ? (
        <div className="space-y-3 p-5" aria-busy="true">
          {[0, 1, 2].map((idx) => (
            <div
              key={idx}
              className="h-20 animate-pulse rounded-xl bg-slate-100"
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
      ) : items.length === 0 ? (
        <div className="flex flex-col items-center justify-center px-6 py-16 text-center">
          <div className="flex h-12 w-12 items-center justify-center rounded-2xl bg-emerald-50 text-emerald-600">
            <CheckCircle2 className="h-6 w-6" aria-hidden="true" />
          </div>
          <h3 className="mt-3 text-sm font-semibold text-slate-900">
            No unassigned readings
          </h3>
          <p className="mt-1 max-w-md text-xs text-slate-500">
            All incoming scale weigh-ins have been matched or reviewed. Any
            unmatched reading will appear here in real time.
          </p>
        </div>
      ) : (
        <ul className="divide-y divide-slate-100">
          {items.map((item) => {
            const selectedProfileId = resolveSelectedProfileId(item);
            const isBusy = Boolean(busyIds[item.id]);

            return (
              <li
                key={item.id}
                className="flex flex-col justify-between gap-4 px-5 py-4 transition-colors hover:bg-slate-50/60 lg:flex-row lg:items-center"
              >
                <div className="space-y-1.5">
                  <div className="flex flex-wrap items-center gap-2.5">
                    <span className="text-lg font-bold tracking-tight text-slate-900">
                      {formatWeight(item.weightKg, unit)}
                    </span>
                    <span className="inline-flex items-center gap-1 rounded-full bg-indigo-50 px-2.5 py-0.5 text-xs font-medium text-indigo-700 ring-1 ring-inset ring-indigo-200">
                      <Cpu className="h-3 w-3" aria-hidden="true" />
                      {item.deviceId}
                    </span>
                    {item.bestDistance !== null &&
                      Number.isFinite(item.bestDistance) && (
                        <span className="inline-flex items-center rounded-full bg-amber-50 px-2.5 py-0.5 text-xs font-medium text-amber-800 ring-1 ring-inset ring-amber-200">
                          Best distance: {item.bestDistance.toFixed(3)}
                        </span>
                      )}
                    {item.candidateProfileName && (
                      <span className="inline-flex items-center rounded-full bg-slate-100 px-2.5 py-0.5 text-xs font-medium text-slate-700">
                        Closest: {item.candidateProfileName}
                      </span>
                    )}
                  </div>

                  <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-slate-500">
                    <span className="inline-flex items-center gap-1">
                      <Clock className="h-3.5 w-3.5" aria-hidden="true" />
                      Measured {formatDateTime(item.measuredAt)}
                    </span>
                    <span>Expires {formatDateTime(item.expiresAt)}</span>
                  </div>
                </div>

                <div className="flex flex-wrap items-center gap-2">
                  <select
                    aria-label={`Assign reading from ${item.deviceId} to profile`}
                    value={selectedProfileId}
                    disabled={isBusy || profiles.length === 0}
                    onChange={(e) =>
                      setSelectedProfileById((prev) => ({
                        ...prev,
                        [item.id]: e.target.value,
                      }))
                    }
                    className="rounded-xl border border-slate-300 bg-white px-3 py-2 text-xs font-medium text-slate-800 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 disabled:opacity-50"
                  >
                    {profiles.length === 0 ? (
                      <option value="">No profiles available</option>
                    ) : (
                      profiles.map((profile) => (
                        <option key={profile.id} value={profile.id}>
                          {profile.name}
                        </option>
                      ))
                    )}
                  </select>

                  <button
                    type="button"
                    disabled={isBusy || !selectedProfileId}
                    onClick={() => void handleClaim(item)}
                    className="inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 px-3.5 py-2 text-xs font-medium text-white shadow-sm transition-colors hover:bg-indigo-700 focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-50"
                  >
                    <UserCheck className="h-3.5 w-3.5" aria-hidden="true" />
                    Claim to Profile
                  </button>

                  <button
                    type="button"
                    disabled={isBusy}
                    onClick={() => void handleDiscard(item.id)}
                    className="inline-flex items-center gap-1.5 rounded-xl border border-rose-200 bg-white px-3 py-2 text-xs font-medium text-rose-700 transition-colors hover:bg-rose-50 focus:outline-none focus:ring-2 focus:ring-rose-500 focus:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-50"
                  >
                    <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                    Discard
                  </button>
                </div>
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}
