import { apiRequest } from './client';
import type {
  CreateMeasurementRequest,
  MeasurementResponse,
} from '../types/api';

export interface ListMeasurementsParams {
  from?: string;
  to?: string;
}

export function listMeasurementsByProfile(
  profileId: string,
  params?: ListMeasurementsParams,
  signal?: AbortSignal,
): Promise<MeasurementResponse[]> {
  const query = new URLSearchParams();
  if (params?.from) {
    query.set('from', params.from);
  }
  if (params?.to) {
    query.set('to', params.to);
  }
  const suffix = query.toString() ? `?${query.toString()}` : '';

  return apiRequest<MeasurementResponse[]>(
    `/measurements/by-profile/${encodeURIComponent(profileId)}${suffix}`,
    { signal },
  );
}

export function createMeasurement(
  payload: CreateMeasurementRequest,
): Promise<MeasurementResponse> {
  return apiRequest<MeasurementResponse>('/measurements', {
    method: 'POST',
    body: payload,
  });
}

export function deleteMeasurement(measurementId: string): Promise<void> {
  return apiRequest<void>(
    `/measurements/${encodeURIComponent(measurementId)}`,
    {
      method: 'DELETE',
    },
  );
}
