import type { ProblemDetail } from '../types/api';

const rawBaseUrl = import.meta.env.VITE_API_BASE_URL || '/api';
export const API_BASE_URL = rawBaseUrl.endsWith('/')
  ? rawBaseUrl.slice(0, -1)
  : rawBaseUrl;

const ERROR_CODE_MESSAGES: Record<string, string> = {
  NO_FACE_DETECTED:
    'No face detected in photo. Try a well-lit front-facing portrait.',
  MULTIPLE_FACES_DETECTED:
    'Multiple faces detected. Please upload a photo containing only one person.',
  LOW_QUALITY_FACE:
    'Face image quality is too low for enrollment. Try a clearer, higher-resolution photo.',
  INFERENCE_UNAVAILABLE:
    'Face inference service is temporarily unavailable. Please try again shortly.',
  INVALID_CREDENTIALS: 'Invalid email or password.',
  EMAIL_ALREADY_EXISTS: 'An account with this email address already exists.',
  REGISTRATION_CLOSED: 'Self-registration is disabled. Contact your household admin.',
};

// In-memory JWT access token store (never persisted to localStorage).
let currentAccessToken: string | null = null;

type RefreshTokenHandler = () => Promise<string | null>;
type AuthFailureHandler = () => void;

let refreshHandler: RefreshTokenHandler | null = null;
let authFailureHandler: AuthFailureHandler | null = null;
let inflightRefreshPromise: Promise<string | null> | null = null;

export function getAccessToken(): string | null {
  return currentAccessToken;
}

export function setAccessToken(token: string | null): void {
  currentAccessToken = token;
}

export function configureAuthHandlers(handlers: {
  onRefresh?: RefreshTokenHandler | null;
  onAuthFailure?: AuthFailureHandler | null;
}): void {
  if ('onRefresh' in handlers) {
    refreshHandler = handlers.onRefresh ?? null;
  }
  if ('onAuthFailure' in handlers) {
    authFailureHandler = handlers.onAuthFailure ?? null;
  }
}

async function performDeduplicatedRefresh(): Promise<string | null> {
  if (!refreshHandler) {
    return null;
  }
  if (!inflightRefreshPromise) {
    inflightRefreshPromise = refreshHandler()
      .catch(() => null)
      .finally(() => {
        inflightRefreshPromise = null;
      });
  }
  return inflightRefreshPromise;
}

export class ApiError extends Error {
  readonly status: number;
  readonly title?: string;
  readonly detail?: string;
  readonly errorCode?: string;
  readonly errors?: Record<string, string | string[]>;

  constructor(status: number, message: string, problem?: ProblemDetail) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.title = problem?.title;
    this.detail = problem?.detail;
    this.errorCode = problem?.errorCode;
    this.errors = problem?.errors;
  }
}

export function isAbortError(error: unknown): boolean {
  return (
    (error instanceof DOMException && error.name === 'AbortError') ||
    (error instanceof Error && error.name === 'AbortError')
  );
}

export function formatApiErrorMessage(
  error: unknown,
  fallback = 'An unexpected error occurred.',
): string {
  if (error instanceof ApiError) {
    if (error.errorCode && ERROR_CODE_MESSAGES[error.errorCode]) {
      return error.detail || ERROR_CODE_MESSAGES[error.errorCode];
    }
    if (error.errors && Object.keys(error.errors).length > 0) {
      const firstEntry = Object.values(error.errors)[0];
      if (Array.isArray(firstEntry) && firstEntry.length > 0) {
        return firstEntry[0];
      }
      if (typeof firstEntry === 'string' && firstEntry.trim().length > 0) {
        return firstEntry;
      }
    }
    return error.detail || error.message || fallback;
  }
  if (error instanceof Error && error.message) {
    return error.message;
  }
  return fallback;
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  signal?: AbortSignal;
  headers?: Record<string, string>;
  skipAuthHeader?: boolean;
  skipAuthRefresh?: boolean;
}

async function parseProblemDetail(
  response: Response,
): Promise<ProblemDetail | undefined> {
  const contentType = response.headers.get('content-type') || '';
  if (
    !contentType.includes('application/json') &&
    !contentType.includes('application/problem+json')
  ) {
    return undefined;
  }
  try {
    return (await response.json()) as ProblemDetail;
  } catch {
    return undefined;
  }
}

function buildHeaders(
  extraHeaders: Record<string, string> | undefined,
  isJsonBody: boolean,
  token: string | null,
  skipAuthHeader: boolean,
): Headers {
  const headers = new Headers(extraHeaders);
  headers.set('Accept', 'application/json, application/problem+json');
  if (isJsonBody) {
    headers.set('Content-Type', 'application/json');
  }
  if (!skipAuthHeader && token && !headers.has('Authorization')) {
    headers.set('Authorization', `Bearer ${token}`);
  }
  return headers;
}

function isAuthEndpoint(normalizedPath: string): boolean {
  return (
    normalizedPath === '/auth/login' ||
    normalizedPath === '/auth/register' ||
    normalizedPath === '/auth/refresh' ||
    normalizedPath === '/auth/logout'
  );
}

export async function apiRequest<T>(
  path: string,
  options: RequestOptions = {},
): Promise<T> {
  const {
    method = 'GET',
    body,
    signal,
    headers: extraHeaders,
    skipAuthHeader = false,
    skipAuthRefresh = false,
  } = options;
  const normalizedPath = path.startsWith('/') ? path : `/${path}`;
  const url = `${API_BASE_URL}${normalizedPath}`;

  let requestBody: BodyInit | undefined;
  let isJsonBody = false;
  if (body instanceof FormData) {
    // Do not set Content-Type so the browser generates the multipart boundary.
    requestBody = body;
  } else if (body !== undefined) {
    isJsonBody = true;
    requestBody = JSON.stringify(body);
  }

  const executeFetch = async (token: string | null): Promise<Response> => {
    const headers = buildHeaders(extraHeaders, isJsonBody, token, skipAuthHeader);
    try {
      return await fetch(url, {
        method,
        headers,
        body: requestBody,
        signal,
        credentials: 'include',
      });
    } catch (error) {
      if (isAbortError(error)) {
        throw error;
      }
      throw new ApiError(
        0,
        'Unable to reach the server. Verify that the HubService API is running.',
      );
    }
  };

  let response = await executeFetch(currentAccessToken);

  if (
    response.status === 401 &&
    !skipAuthRefresh &&
    !isAuthEndpoint(normalizedPath)
  ) {
    const refreshedToken = await performDeduplicatedRefresh();
    if (refreshedToken) {
      currentAccessToken = refreshedToken;
      response = await executeFetch(refreshedToken);
    } else {
      currentAccessToken = null;
      authFailureHandler?.();
    }
  }

  if (!response.ok) {
    const problem = await parseProblemDetail(response);
    const mappedCodeMessage =
      problem?.errorCode && ERROR_CODE_MESSAGES[problem.errorCode]
        ? ERROR_CODE_MESSAGES[problem.errorCode]
        : undefined;
    const message =
      problem?.detail ||
      mappedCodeMessage ||
      problem?.title ||
      `Request failed with status ${response.status}`;
    throw new ApiError(response.status, message, problem);
  }

  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  if (!text) {
    return undefined as T;
  }

  return JSON.parse(text) as T;
}
