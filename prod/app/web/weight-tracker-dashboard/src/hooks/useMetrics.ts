import { useCallback, useEffect, useRef, useState } from 'react';
import { formatApiErrorMessage, isAbortError } from '../api/client';
import {
  createHealthMetric as apiCreateHealthMetric,
  deleteHealthMetric as apiDeleteHealthMetric,
  listHealthMetrics,
} from '../api/metrics';
import type {
  CreateHealthMetricRequest,
  HealthMetricResponse,
} from '../types/api';
import { toTimestampMs } from '../utils/dates';

function sortDescending(items: HealthMetricResponse[]): HealthMetricResponse[] {
  return [...items].sort(
    (a, b) => toTimestampMs(b.measuredAt) - toTimestampMs(a.measuredAt),
  );
}

export function useMetrics(profileId: string | null, metricType: string) {
  const [metrics, setMetrics] = useState<HealthMetricResponse[]>([]);
  const [isLoadingMetrics, setIsLoadingMetrics] = useState<boolean>(false);
  const [metricsError, setMetricsError] = useState<string | null>(null);
  const abortControllerRef = useRef<AbortController | null>(null);

  const refreshMetrics = useCallback(
    async (options?: { silent?: boolean }) => {
      abortControllerRef.current?.abort();

      if (!profileId || !metricType) {
        setMetrics([]);
        setMetricsError(null);
        setIsLoadingMetrics(false);
        return;
      }

      const controller = new AbortController();
      abortControllerRef.current = controller;

      if (!options?.silent) {
        setIsLoadingMetrics(true);
      }
      setMetricsError(null);

      try {
        const data = await listHealthMetrics(
          { profileId, metricType },
          controller.signal,
        );
        setMetrics(sortDescending(data));
      } catch (error) {
        if (isAbortError(error)) {
          return;
        }
        setMetricsError(
          formatApiErrorMessage(error, 'Failed to load health metrics.'),
        );
      } finally {
        if (abortControllerRef.current === controller) {
          setIsLoadingMetrics(false);
        }
      }
    },
    [profileId, metricType],
  );

  useEffect(() => {
    void refreshMetrics();
    return () => {
      abortControllerRef.current?.abort();
    };
  }, [refreshMetrics]);

  const recordMetric = useCallback(
    async (payload: CreateHealthMetricRequest): Promise<HealthMetricResponse> => {
      const created = await apiCreateHealthMetric(payload);
      if (
        created.profileId === profileId &&
        created.metricType === metricType
      ) {
        setMetrics((prev) => sortDescending([created, ...prev]));
      }
      return created;
    },
    [profileId, metricType],
  );

  const deleteMetric = useCallback(async (metricId: string): Promise<void> => {
    await apiDeleteHealthMetric(metricId);
    setMetrics((prev) => prev.filter((item) => item.id !== metricId));
  }, []);

  return {
    metrics,
    isLoadingMetrics,
    metricsError,
    refreshMetrics,
    recordMetric,
    deleteMetric,
  };
}
