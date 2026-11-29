import { apiRequest } from './client';
import type {
  AuthResponse,
  AuthUser,
  LoginRequest,
  RegisterRequest,
  SseTicketResponse,
} from '../types/api';

export function login(payload: LoginRequest): Promise<AuthResponse> {
  return apiRequest<AuthResponse>('/auth/login', {
    method: 'POST',
    body: payload,
    skipAuthHeader: true,
    skipAuthRefresh: true,
  });
}

export function register(payload: RegisterRequest): Promise<AuthResponse> {
  return apiRequest<AuthResponse>('/auth/register', {
    method: 'POST',
    body: payload,
    skipAuthHeader: true,
    skipAuthRefresh: true,
  });
}

export function refreshSession(signal?: AbortSignal): Promise<AuthResponse> {
  return apiRequest<AuthResponse>('/auth/refresh', {
    method: 'POST',
    signal,
    skipAuthHeader: true,
    skipAuthRefresh: true,
  });
}

export function logout(): Promise<void> {
  return apiRequest<void>('/auth/logout', {
    method: 'POST',
    skipAuthRefresh: true,
  });
}

export function getMe(signal?: AbortSignal): Promise<AuthUser> {
  return apiRequest<AuthUser>('/auth/me', { signal });
}

export function createSseTicket(
  signal?: AbortSignal,
): Promise<SseTicketResponse> {
  return apiRequest<SseTicketResponse>('/auth/sse-ticket', {
    method: 'POST',
    signal,
  });
}
