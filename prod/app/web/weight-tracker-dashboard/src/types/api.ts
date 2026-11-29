export type WeightUnit = 'kg' | 'g';

export interface ProfileResponse {
  id: string;
  name: string;
  embeddingCount: number;
  measurementCount: number;
  createdAt: string;
  updatedAt: string;
}

export interface CreateProfileRequest {
  name: string;
}

export interface UpdateProfileRequest {
  name: string;
}

export interface EmbeddingResponse {
  id: string;
  profileId: string;
  modelVersion: string;
  detectionConfidence: number | null;
  createdAt: string;
}

export interface MeasurementResponse {
  id: string;
  profileId: string;
  weightKg: number;
  sourceDeviceId: string | null;
  matchDistance: number | null;
  measuredAt: string;
  recordedAt: string;
}

export interface CreateMeasurementRequest {
  profileId: string;
  weightKg: number;
  measuredAt: string;
}

export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  errorCode?: string;
  errors?: Record<string, string | string[]>;
}

export type SseEventType = 'measurement.recorded' | 'measurement.failed';

export interface SseMeasurementEvent {
  type: SseEventType | string;
  measurementId?: string;
  profileId?: string;
  profileName?: string;
  weightKg?: number;
  measuredAt?: string;
  reason?: string;
}

export type LiveConnectionState = 'connected' | 'connecting' | 'disconnected';
