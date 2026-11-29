import { useCallback, useEffect, useRef, useState } from 'react';
import { formatApiErrorMessage, isAbortError } from '../api/client';
import {
  createMeasurement,
  deleteMeasurement as apiDeleteMeasurement,
  listMeasurementsByProfile,
} from '../api/measurements';
import type {
  CreateMeasurementRequest,
  MeasurementResponse,
} from '../types/api';
import { toTimestampMs } from '../utils/dates';

function sortDescending(items: MeasurementResponse[]): MeasurementResponse[] {
  return [...items].sort(
    (a, b) => toTimestampMs(b.measuredAt) - toTimestampMs(a.measuredAt),
  );
}

export function useMeasurements(profileId: string | null) {
  const [measurements, setMeasurements] = useState<MeasurementResponse[]>([]);
  const [isLoadingMeasurements, setIsLoadingMeasurements] =
    useState<boolean>(false);
  const [measurementsError, setMeasurementsError] = useState<string | null>(
    null,
  );
  const abortControllerRef = useRef<AbortController | null>(null);

  const refreshMeasurements = useCallback(
    async (options?: { silent?: boolean }) => {
      abortControllerRef.current?.abort();

      if (!profileId) {
        setMeasurements([]);
        setMeasurementsError(null);
        setIsLoadingMeasurements(false);
        return;
      }

      const controller = new AbortController();
      abortControllerRef.current = controller;

      if (!options?.silent) {
        setIsLoadingMeasurements(true);
      }
      setMeasurementsError(null);

      try {
        const data = await listMeasurementsByProfile(
          profileId,
          undefined,
          controller.signal,
        );
        setMeasurements(sortDescending(data));
      } catch (error) {
        if (isAbortError(error)) {
          return;
        }
        setMeasurementsError(
          formatApiErrorMessage(error, 'Failed to load measurements.'),
        );
      } finally {
        if (abortControllerRef.current === controller) {
          setIsLoadingMeasurements(false);
        }
      }
    },
    [profileId],
  );

  useEffect(() => {
    void refreshMeasurements();
    return () => {
      abortControllerRef.current?.abort();
    };
  }, [refreshMeasurements]);

  const addManualMeasurement = useCallback(
    async (payload: CreateMeasurementRequest): Promise<MeasurementResponse> => {
      const created = await createMeasurement(payload);
      setMeasurements((prev) => sortDescending([created, ...prev]));
      return created;
    },
    [],
  );

  const deleteMeasurement = useCallback(
    async (measurementId: string): Promise<void> => {
      await apiDeleteMeasurement(measurementId);
      setMeasurements((prev) => prev.filter((item) => item.id !== measurementId));
    },
    [],
  );

  return {
    measurements,
    isLoadingMeasurements,
    measurementsError,
    refreshMeasurements,
    addManualMeasurement,
    deleteMeasurement,
  };
}
