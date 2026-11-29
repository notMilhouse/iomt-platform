import { apiRequest } from './client';
import type {
  CreateHealthMetricRequest,
  HealthMetricResponse,
} from '../types/api';

export interface ListHealthMetricsParams {
  profileId?: string;
  clusterId?: string;
  metricType?: string;
  from?: string;
  to?: string;
}

interface MetricPageEnvelope {
  content: HealthMetricResponse[];
}

export async function listHealthMetrics(
  params?: ListHealthMetricsParams,
  signal?: AbortSignal,
): Promise<HealthMetricResponse[]> {
  const query = new URLSearchParams();
  if (params?.profileId) {
    query.set('profileId', params.profileId);
  }
  if (params?.clusterId) {
    query.set('clusterId', params.clusterId);
  }
  if (params?.metricType) {
    query.set('metricType', params.metricType);
  }
  if (params?.from) {
    query.set('from', params.from);
  }
  if (params?.to) {
    query.set('to', params.to);
  }

  const suffix = query.toString() ? `?${query.toString()}` : '';
  const result = await apiRequest<HealthMetricResponse[] | MetricPageEnvelope>(
    `/metrics${suffix}`,
    { signal },
  );

  if (Array.isArray(result)) {
    return result;
  }
  if (result && Array.isArray(result.content)) {
    return result.content;
  }
  return [];
}

export function createHealthMetric(
  payload: CreateHealthMetricRequest,
): Promise<HealthMetricResponse> {
  return apiRequest<HealthMetricResponse>('/metrics', {
    method: 'POST',
    body: payload,
  });
}

export function deleteHealthMetric(metricId: string): Promise<void> {
  return apiRequest<void>(`/metrics/${encodeURIComponent(metricId)}`, {
    method: 'DELETE',
  });
}
