export type WeightUnit = 'kg' | 'g';

export type AuthRole = 'ADMIN' | 'MEMBER';

export interface AuthUser {
  id: string;
  email: string;
  role: AuthRole;
  householdId: string;
  householdName: string;
}

export interface AuthResponse {
  accessToken: string;
  expiresInSeconds: number;
  user: AuthUser;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface RegisterRequest {
  email: string;
  password: string;
  householdName?: string;
}

export interface SseTicketResponse {
  ticket: string;
  expiresInSeconds: number;
}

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

export interface DeviceModuleResponse {
  id: string;
  clusterId: string;
  clusterSlug: string;
  clusterName: string;
  deviceId: string;
  displayName: string;
  deviceType: string;
  capabilities: Record<string, unknown>;
  firmwareVersion: string | null;
  status: 'online' | 'offline';
  lastSeenAt: string | null;
  createdAt: string;
}

export interface UpdateDeviceRequest {
  displayName?: string;
  clusterId?: string;
}

export type ClusterNodeType =
  | 'SITE'
  | 'BUILDING'
  | 'FLOOR'
  | 'WARD'
  | 'ROOM'
  | 'CLUSTER';

export interface ClusterTreeNodeResponse {
  id: string;
  slug: string;
  name: string;
  location: string | null;
  nodeType: ClusterNodeType | string;
  path: string;
  directDeviceCount: number;
  subtreeDeviceCount: number;
  onlineDeviceCount: number;
  children: ClusterTreeNodeResponse[];
}

export interface UnassignedMeasurementResponse {
  id: string;
  deviceId: string;
  weightKg: number;
  bestDistance: number | null;
  candidateProfileId: string | null;
  candidateProfileName: string | null;
  measuredAt: string;
  recordedAt: string;
  expiresAt: string;
}

export interface ClaimUnassignedRequest {
  profileId: string;
}

export interface HealthMetricResponse {
  id: string;
  profileId: string;
  clusterId: string | null;
  sourceDeviceId: string | null;
  metricType: string;
  value: number;
  unit: string;
  matchModality: string | null;
  matchConfidence: number | null;
  metadata: Record<string, unknown>;
  measuredAt: string;
  recordedAt: string;
}

export interface CreateHealthMetricRequest {
  profileId: string;
  metricType: string;
  value: number;
  unit: string;
  measuredAt?: string;
  sourceDeviceId?: string;
  metadata?: Record<string, unknown>;
}

export interface ProblemDetail {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  errorCode?: string;
  errors?: Record<string, string | string[]>;
}

export type SseEventType =
  | 'measurement.recorded'
  | 'measurement.failed'
  | 'measurement.unassigned'
  | 'device.status';

export interface SseMeasurementEvent {
  type: SseEventType | string;
  measurementId?: string;
  unassignedId?: string;
  profileId?: string;
  profileName?: string;
  deviceId?: string;
  status?: 'online' | 'offline' | string;
  weightKg?: number;
  bestDistance?: number | null;
  measuredAt?: string;
  reason?: string;
}

export type LiveConnectionState = 'connected' | 'connecting' | 'disconnected';
