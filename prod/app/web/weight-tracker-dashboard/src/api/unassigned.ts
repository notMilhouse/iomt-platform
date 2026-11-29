import { apiRequest } from './client';
import type {
  ClaimUnassignedRequest,
  MeasurementResponse,
  UnassignedMeasurementResponse,
} from '../types/api';

export function listUnassignedMeasurements(
  signal?: AbortSignal,
): Promise<UnassignedMeasurementResponse[]> {
  return apiRequest<UnassignedMeasurementResponse[]>(
    '/measurements/unassigned',
    { signal },
  );
}

export function claimUnassignedMeasurement(
  id: string,
  payload: ClaimUnassignedRequest,
): Promise<MeasurementResponse> {
  return apiRequest<MeasurementResponse>(
    `/measurements/unassigned/${encodeURIComponent(id)}/claim`,
    {
      method: 'POST',
      body: payload,
    },
  );
}

export function discardUnassignedMeasurement(id: string): Promise<void> {
  return apiRequest<void>(
    `/measurements/unassigned/${encodeURIComponent(id)}`,
    {
      method: 'DELETE',
    },
  );
}
