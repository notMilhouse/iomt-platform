import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

const mockCreateSseTicket = vi.fn<() => Promise<{ ticket: string; expiresInSeconds: number }>>();

vi.mock('./auth', () => ({
  createSseTicket: (...args: unknown[]) => mockCreateSseTicket(...(args as [])),
}));

import { subscribeToMeasurementEvents } from './events';

class MockEventSource {
  static instances: MockEventSource[] = [];
  readonly url: string;
  onopen: (() => void) | null = null;
  onmessage: ((event: MessageEvent) => void) | null = null;
  onerror: (() => void) | null = null;
  listeners = new Map<string, EventListener[]>();
  closed = false;

  constructor(url: string) {
    this.url = url;
    MockEventSource.instances.push(this);
  }

  addEventListener(type: string, listener: EventListener) {
    const list = this.listeners.get(type) ?? [];
    list.push(listener);
    this.listeners.set(type, list);
  }

  close() {
    this.closed = true;
  }

  emit(type: string, payload: unknown) {
    const event = new MessageEvent(type, { data: JSON.stringify(payload) });
    for (const listener of this.listeners.get(type) ?? []) {
      listener(event);
    }
  }
}

describe('subscribeToMeasurementEvents ticket auth', () => {
  const originalEventSource = globalThis.EventSource;

  beforeEach(() => {
    vi.useFakeTimers();
    vi.clearAllMocks();
    MockEventSource.instances = [];
    globalThis.EventSource = MockEventSource as unknown as typeof EventSource;
  });

  afterEach(() => {
    vi.useRealTimers();
    globalThis.EventSource = originalEventSource;
  });

  it('fetches a one-time SSE ticket before opening EventSource and re-fetches a fresh ticket on reconnect', async () => {
    mockCreateSseTicket
      .mockResolvedValueOnce({ ticket: 'ticket-one', expiresInSeconds: 30 })
      .mockResolvedValueOnce({ ticket: 'ticket-two', expiresInSeconds: 30 });

    const onEvent = vi.fn();
    const onStatusChange = vi.fn();

    const unsubscribe = subscribeToMeasurementEvents({
      onEvent,
      onStatusChange,
    });

    await vi.waitFor(() => {
      expect(MockEventSource.instances).toHaveLength(1);
    });

    const firstSource = MockEventSource.instances[0];
    expect(firstSource.url).toBe('/api/events/stream?ticket=ticket-one');
    firstSource.onopen?.();
    expect(onStatusChange).toHaveBeenLastCalledWith('connected');

    firstSource.emit('measurement.unassigned', {
      unassignedId: 'un-9',
      weightKg: 74.2,
    });
    expect(onEvent).toHaveBeenCalledWith(
      expect.objectContaining({
        type: 'measurement.unassigned',
        unassignedId: 'un-9',
      }),
    );

    // Trigger error to force reconnect with a brand-new ticket
    firstSource.onerror?.();
    expect(firstSource.closed).toBe(true);
    expect(onStatusChange).toHaveBeenLastCalledWith('disconnected');

    await vi.advanceTimersByTimeAsync(2000);

    await vi.waitFor(() => {
      expect(MockEventSource.instances).toHaveLength(2);
    });
    expect(MockEventSource.instances[1].url).toBe(
      '/api/events/stream?ticket=ticket-two',
    );

    unsubscribe();
    expect(MockEventSource.instances[1].closed).toBe(true);
  });
});
