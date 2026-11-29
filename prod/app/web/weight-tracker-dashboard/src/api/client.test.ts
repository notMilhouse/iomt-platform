import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  apiRequest,
  configureAuthHandlers,
  getAccessToken,
  setAccessToken,
} from './client';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('apiRequest auth and silent refresh', () => {
  const originalFetch = globalThis.fetch;

  beforeEach(() => {
    setAccessToken(null);
    configureAuthHandlers({ onRefresh: null, onAuthFailure: null });
    window.localStorage.clear();
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
    setAccessToken(null);
    configureAuthHandlers({ onRefresh: null, onAuthFailure: null });
  });

  it('attaches Bearer token from memory, sets credentials include, and never stores token in localStorage', async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(jsonResponse({ ok: true }));
    globalThis.fetch = fetchMock;

    setAccessToken('in-memory-jwt-123');
    expect(getAccessToken()).toBe('in-memory-jwt-123');
    expect(window.localStorage.length).toBe(0);

    await apiRequest<{ ok: boolean }>('/profiles');

    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [, init] = fetchMock.mock.calls[0];
    expect(init?.credentials).toBe('include');
    expect(new Headers(init?.headers).get('Authorization')).toBe(
      'Bearer in-memory-jwt-123',
    );
  });

  it('deduplicates concurrent 401 refreshes and retries each request once with the new token', async () => {
    const fetchMock = vi.fn<typeof fetch>().mockImplementation(async (_url, init) => {
      const auth = new Headers(init?.headers).get('Authorization');
      if (auth === 'Bearer refreshed-jwt') {
        return jsonResponse({ ok: true });
      }
      return jsonResponse({ detail: 'Token expired' }, 401);
    });
    globalThis.fetch = fetchMock;

    const onRefresh = vi.fn<() => Promise<string | null>>(async () => {
      await new Promise((resolve) => setTimeout(resolve, 10));
      return 'refreshed-jwt';
    });
    configureAuthHandlers({ onRefresh });

    setAccessToken('expired-jwt');
    const [res1, res2] = await Promise.all([
      apiRequest<{ ok: boolean }>('/profiles'),
      apiRequest<{ ok: boolean }>('/devices'),
    ]);

    expect(res1).toEqual({ ok: true });
    expect(res2).toEqual({ ok: true });
    expect(onRefresh).toHaveBeenCalledTimes(1);
    expect(fetchMock).toHaveBeenCalledTimes(4);
    expect(getAccessToken()).toBe('refreshed-jwt');
  });

  it('clears token and invokes auth failure callback when silent refresh fails', async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(jsonResponse({ detail: 'Unauthorized' }, 401));
    globalThis.fetch = fetchMock;

    const onRefresh = vi.fn<() => Promise<string | null>>().mockResolvedValue(null);
    const onAuthFailure = vi.fn();
    configureAuthHandlers({ onRefresh, onAuthFailure });

    setAccessToken('stale-jwt');
    await expect(apiRequest('/profiles')).rejects.toMatchObject({
      status: 401,
    });

    expect(onRefresh).toHaveBeenCalledTimes(1);
    expect(onAuthFailure).toHaveBeenCalledTimes(1);
    expect(getAccessToken()).toBeNull();
  });
});
