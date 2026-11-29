import { useCallback, useEffect, useRef, useState } from 'react';
import { formatApiErrorMessage, isAbortError } from '../api/client';
import {
  claimUnassignedMeasurement as apiClaimUnassigned,
  discardUnassignedMeasurement as apiDiscardUnassigned,
  listUnassignedMeasurements,
} from '../api/unassigned';
import type {
  MeasurementResponse,
  UnassignedMeasurementResponse,
} from '../types/api';
import { toTimestampMs } from '../utils/dates';

function sortNewestFirst(
  items: UnassignedMeasurementResponse[],
): UnassignedMeasurementResponse[] {
  return [...items].sort(
    (a, b) => toTimestampMs(b.measuredAt) - toTimestampMs(a.measuredAt),
  );
}

export function useUnassigned(enabled = true) {
  const [unassigned, setUnassigned] = useState<UnassignedMeasurementResponse[]>(
    [],
  );
  const [isLoadingUnassigned, setIsLoadingUnassigned] =
    useState<boolean>(false);
  const [unassignedError, setUnassignedError] = useState<string | null>(null);
  const abortControllerRef = useRef<AbortController | null>(null);

  const refreshUnassigned = useCallback(
    async (options?: { silent?: boolean }) => {
      abortControllerRef.current?.abort();

      if (!enabled) {
        setUnassigned([]);
        setUnassignedError(null);
        setIsLoadingUnassigned(false);
        return;
      }

      const controller = new AbortController();
      abortControllerRef.current = controller;

      if (!options?.silent) {
        setIsLoadingUnassigned(true);
      }
      setUnassignedError(null);

      try {
        const data = await listUnassignedMeasurements(controller.signal);
        setUnassigned(sortNewestFirst(data));
      } catch (error) {
        if (isAbortError(error)) {
          return;
        }
        setUnassignedError(
          formatApiErrorMessage(
            error,
            'Failed to load unassigned measurements.',
          ),
        );
      } finally {
        if (abortControllerRef.current === controller) {
          setIsLoadingUnassigned(false);
        }
      }
    },
    [enabled],
  );

  useEffect(() => {
    void refreshUnassigned();
    return () => {
      abortControllerRef.current?.abort();
    };
  }, [refreshUnassigned]);

  const claimMeasurement = useCallback(
    async (id: string, profileId: string): Promise<MeasurementResponse> => {
      const claimed = await apiClaimUnassigned(id, { profileId });
      setUnassigned((prev) => prev.filter((item) => item.id !== id));
      return claimed;
    },
    [],
  );

  const discardMeasurement = useCallback(async (id: string): Promise<void> => {
    await apiDiscardUnassigned(id);
    setUnassigned((prev) => prev.filter((item) => item.id !== id));
  }, []);

  return {
    unassigned,
    isLoadingUnassigned,
    unassignedError,
    refreshUnassigned,
    claimMeasurement,
    discardMeasurement,
  };
}
