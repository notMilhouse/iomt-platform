import { apiRequest } from './client';
import type {
  ClusterTreeNodeResponse,
  DeviceModuleResponse,
  UpdateDeviceRequest,
} from '../types/api';

export function listDevices(
  signal?: AbortSignal,
): Promise<DeviceModuleResponse[]> {
  return apiRequest<DeviceModuleResponse[]>('/devices', { signal });
}

export function getClusterTree(
  signal?: AbortSignal,
): Promise<ClusterTreeNodeResponse[]> {
  return apiRequest<ClusterTreeNodeResponse[]>('/clusters/tree', { signal });
}

export function getDevice(
  deviceId: string,
  signal?: AbortSignal,
): Promise<DeviceModuleResponse> {
  return apiRequest<DeviceModuleResponse>(
    `/devices/${encodeURIComponent(deviceId)}`,
    { signal },
  );
}

export function updateDevice(
  deviceId: string,
  payload: UpdateDeviceRequest,
): Promise<DeviceModuleResponse> {
  return apiRequest<DeviceModuleResponse>(
    `/devices/${encodeURIComponent(deviceId)}`,
    {
      method: 'PUT',
      body: payload,
    },
  );
}
