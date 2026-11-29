import { useEffect, useState } from 'react';
import { AlertCircle, AlertTriangle, Loader2 } from 'lucide-react';
import { formatApiErrorMessage } from '../../api/client';
import type { MeasurementResponse, WeightUnit } from '../../types/api';
import { formatDateTime } from '../../utils/dates';
import { formatWeight } from '../../utils/units';
import { Modal } from '../common/Modal';

export interface DeleteMeasurementModalProps {
  measurement: MeasurementResponse | null;
  unit: WeightUnit;
  onClose: () => void;
  onDeleteMeasurement: (measurementId: string) => Promise<void>;
  onSuccess: (measurement: MeasurementResponse) => void;
}

export function DeleteMeasurementModal({
  measurement,
  unit,
  onClose,
  onDeleteMeasurement,
  onSuccess,
}: DeleteMeasurementModalProps) {
  const [error, setError] = useState<string | null>(null);
  const [isDeleting, setIsDeleting] = useState(false);

  useEffect(() => {
    if (measurement) {
      setError(null);
      setIsDeleting(false);
    }
  }, [measurement]);

  const handleConfirm = async () => {
    if (!measurement) {
      return;
    }

    setError(null);
    setIsDeleting(true);

    try {
      await onDeleteMeasurement(measurement.id);
      onSuccess(measurement);
      onClose();
    } catch (err) {
      setError(formatApiErrorMessage(err, 'Failed to delete measurement.'));
    } finally {
      setIsDeleting(false);
    }
  };

  return (
    <Modal
      isOpen={Boolean(measurement)}
      onClose={onClose}
      title="Delete Measurement"
      preventClose={isDeleting}
      maxWidthClassName="max-w-md"
    >
      <div className="space-y-4">
        <div className="flex items-start gap-3 rounded-xl border border-amber-200 bg-amber-50 p-3.5 text-sm text-amber-900">
          <AlertTriangle
            className="mt-0.5 h-5 w-5 shrink-0 text-amber-600"
            aria-hidden="true"
          />
          <div>
            <p className="font-semibold">Remove this weight entry?</p>
            {measurement && (
              <p className="mt-1 text-xs leading-relaxed text-amber-800">
                <strong>{formatWeight(measurement.weightKg, unit)}</strong>{' '}
                recorded on {formatDateTime(measurement.measuredAt)} will be
                permanently deleted.
              </p>
            )}
          </div>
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
            disabled={isDeleting}
            className="rounded-xl border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 focus:outline-none focus:ring-2 focus:ring-indigo-500 disabled:opacity-50"
          >
            Cancel
          </button>
          <button
            type="button"
            onClick={() => void handleConfirm()}
            disabled={isDeleting}
            className="inline-flex items-center gap-2 rounded-xl bg-rose-600 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-rose-700 focus:outline-none focus:ring-2 focus:ring-rose-500 focus:ring-offset-2 disabled:opacity-60"
          >
            {isDeleting && (
              <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
            )}
            Delete Entry
          </button>
        </div>
      </div>
    </Modal>
  );
}
