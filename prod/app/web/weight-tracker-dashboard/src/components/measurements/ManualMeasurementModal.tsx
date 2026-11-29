import { useEffect, useState, type FormEvent } from 'react';
import { AlertCircle, Loader2 } from 'lucide-react';
import { formatApiErrorMessage } from '../../api/client';
import type {
  CreateMeasurementRequest,
  MeasurementResponse,
  ProfileResponse,
  WeightUnit,
} from '../../types/api';
import {
  fromDateTimeLocalValue,
  toDateTimeLocalValue,
} from '../../utils/dates';
import { toKilograms } from '../../utils/units';
import { Modal } from '../common/Modal';

export interface ManualMeasurementModalProps {
  profile: ProfileResponse | null;
  unit: WeightUnit;
  onClose: () => void;
  onCreateMeasurement: (
    payload: CreateMeasurementRequest,
  ) => Promise<MeasurementResponse>;
  onSuccess: (created: MeasurementResponse) => void;
}

export function ManualMeasurementModal({
  profile,
  unit,
  onClose,
  onCreateMeasurement,
  onSuccess,
}: ManualMeasurementModalProps) {
  const [weightInput, setWeightInput] = useState('');
  const [measuredAtInput, setMeasuredAtInput] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  useEffect(() => {
    if (profile) {
      setWeightInput('');
      setMeasuredAtInput(toDateTimeLocalValue(new Date()));
      setError(null);
      setIsSubmitting(false);
    }
  }, [profile]);

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!profile) {
      return;
    }

    const parsedWeight = Number(weightInput);
    if (!weightInput.trim() || !Number.isFinite(parsedWeight)) {
      setError('Enter a valid numeric weight.');
      return;
    }

    const weightKg = toKilograms(parsedWeight, unit);
    if (weightKg <= 0 || weightKg > 999.99) {
      setError(
        unit === 'g'
          ? 'Weight must be between 10 g and 999,990 g.'
          : 'Weight must be greater than 0 and at most 999.99 kg.',
      );
      return;
    }

    const measuredAtIso = fromDateTimeLocalValue(measuredAtInput);
    if (!measuredAtIso) {
      setError('Enter a valid measurement date and time.');
      return;
    }

    setError(null);
    setIsSubmitting(true);

    try {
      const created = await onCreateMeasurement({
        profileId: profile.id,
        weightKg,
        measuredAt: measuredAtIso,
      });
      onSuccess(created);
      onClose();
    } catch (err) {
      setError(formatApiErrorMessage(err, 'Failed to record measurement.'));
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <Modal
      isOpen={Boolean(profile)}
      onClose={onClose}
      title="Record Manual Weight"
      description={`Add a weight measurement for ${profile?.name ?? ''}.`}
      preventClose={isSubmitting}
      maxWidthClassName="max-w-md"
    >
      <form onSubmit={handleSubmit} className="space-y-4" noValidate>
        <div>
          <label
            htmlFor="manual-weight-input"
            className="block text-sm font-medium text-slate-700"
          >
            Weight ({unit}) <span className="text-rose-500">*</span>
          </label>
          <input
            id="manual-weight-input"
            type="number"
            inputMode="decimal"
            step={unit === 'g' ? '1' : '0.01'}
            min={unit === 'g' ? '10' : '0.01'}
            max={unit === 'g' ? '999990' : '999.99'}
            value={weightInput}
            onChange={(event) => {
              setWeightInput(event.target.value);
              if (error) setError(null);
            }}
            placeholder={unit === 'g' ? 'e.g., 78650' : 'e.g., 78.65'}
            required
            disabled={isSubmitting}
            className="mt-1.5 block w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 disabled:bg-slate-100"
          />
        </div>

        <div>
          <label
            htmlFor="manual-measured-at"
            className="block text-sm font-medium text-slate-700"
          >
            Measured At <span className="text-rose-500">*</span>
          </label>
          <input
            id="manual-measured-at"
            type="datetime-local"
            value={measuredAtInput}
            onChange={(event) => {
              setMeasuredAtInput(event.target.value);
              if (error) setError(null);
            }}
            required
            disabled={isSubmitting}
            className="mt-1.5 block w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 disabled:bg-slate-100"
          />
        </div>

        {error && (
          <div
            role="alert"
            className="flex items-start gap-2 rounded-xl border border-rose-200 bg-rose-50 p-3 text-xs text-rose-700"
          >
            <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <span>{error}</span>
          </div>
        )}

        <div className="flex items-center justify-end gap-2.5 border-t border-slate-100 pt-4">
          <button
            type="button"
            onClick={onClose}
            disabled={isSubmitting}
            className="rounded-xl border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 focus:outline-none focus:ring-2 focus:ring-indigo-500 disabled:opacity-50"
          >
            Cancel
          </button>
          <button
            type="submit"
            disabled={isSubmitting}
            className="inline-flex items-center gap-2 rounded-xl bg-indigo-600 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-indigo-700 focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2 disabled:opacity-60"
          >
            {isSubmitting && (
              <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
            )}
            Save Entry
          </button>
        </div>
      </form>
    </Modal>
  );
}
