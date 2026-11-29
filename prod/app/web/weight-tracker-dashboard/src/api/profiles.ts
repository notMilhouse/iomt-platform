import { apiRequest } from './client';
import type {
  CreateProfileRequest,
  ProfileResponse,
  UpdateProfileRequest,
} from '../types/api';

export function listProfiles(signal?: AbortSignal): Promise<ProfileResponse[]> {
  return apiRequest<ProfileResponse[]>('/profiles', { signal });
}

export function getProfile(
  profileId: string,
  signal?: AbortSignal,
): Promise<ProfileResponse> {
  return apiRequest<ProfileResponse>(`/profiles/${encodeURIComponent(profileId)}`, {
    signal,
  });
}

export function createProfile(
  payload: CreateProfileRequest,
): Promise<ProfileResponse> {
  return apiRequest<ProfileResponse>('/profiles', {
    method: 'POST',
    body: payload,
  });
}

export function updateProfile(
  profileId: string,
  payload: UpdateProfileRequest,
): Promise<ProfileResponse> {
  return apiRequest<ProfileResponse>(`/profiles/${encodeURIComponent(profileId)}`, {
    method: 'PUT',
    body: payload,
  });
}

export function deleteProfile(profileId: string): Promise<void> {
  return apiRequest<void>(`/profiles/${encodeURIComponent(profileId)}`, {
    method: 'DELETE',
  });
}
