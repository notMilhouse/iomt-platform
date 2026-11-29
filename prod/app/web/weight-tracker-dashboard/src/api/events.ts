import { createSseTicket } from './auth';
import { API_BASE_URL, isAbortError } from './client';
import type { LiveConnectionState, SseMeasurementEvent } from '../types/api';

export interface EventStreamCallbacks {
  onEvent: (event: SseMeasurementEvent) => void;
  onStatusChange?: (status: LiveConnectionState) => void;
}

const INITIAL_RETRY_MS = 2000;
const MAX_RETRY_MS = 30000;

const SUPPORTED_EVENTS = [
  'measurement.recorded',
  'measurement.failed',
  'measurement.unassigned',
  'device.status',
] as const;

function parseEventData(
  rawData: string,
  fallbackType: string,
): SseMeasurementEvent | null {
  try {
    const parsed = JSON.parse(rawData) as Partial<SseMeasurementEvent>;
    return {
      ...parsed,
      type: parsed.type || fallbackType,
    };
  } catch {
    return null;
  }
}

/**
 * Opens an authenticated EventSource connection to HubService SSE stream using a
 * short-lived one-time SSE ticket, re-fetching a fresh ticket on every reconnect.
 */
export function subscribeToMeasurementEvents(
  callbacks: EventStreamCallbacks,
): () => void {
  if (typeof EventSource === 'undefined') {
    callbacks.onStatusChange?.('disconnected');
    return () => {};
  }

  let eventSource: EventSource | null = null;
  let ticketAbortController: AbortController | null = null;
  let retryTimer: number | null = null;
  let retryDelayMs = INITIAL_RETRY_MS;
  let isDisposed = false;

  const clearRetryTimer = () => {
    if (retryTimer !== null) {
      window.clearTimeout(retryTimer);
      retryTimer = null;
    }
  };

  const scheduleReconnect = () => {
    if (isDisposed) {
      return;
    }
    clearRetryTimer();
    const delay = retryDelayMs;
    retryDelayMs = Math.min(retryDelayMs * 2, MAX_RETRY_MS);
    retryTimer = window.setTimeout(() => {
      void connect();
    }, delay);
  };

  const connect = async () => {
    if (isDisposed) {
      return;
    }
    callbacks.onStatusChange?.('connecting');

    ticketAbortController?.abort();
    const controller = new AbortController();
    ticketAbortController = controller;

    let ticket: string;
    try {
      const response = await createSseTicket(controller.signal);
      ticket = response.ticket;
    } catch (error) {
      if (isDisposed || isAbortError(error)) {
        return;
      }
      callbacks.onStatusChange?.('disconnected');
      scheduleReconnect();
      return;
    }

    if (isDisposed) {
      return;
    }

    const streamUrl = `${API_BASE_URL}/events/stream?ticket=${encodeURIComponent(ticket)}`;
    const source = new EventSource(streamUrl);
    eventSource = source;

    source.onopen = () => {
      if (isDisposed) {
        return;
      }
      retryDelayMs = INITIAL_RETRY_MS;
      callbacks.onStatusChange?.('connected');
    };

    const handleNamedEvent = (eventType: string) => (event: MessageEvent) => {
      if (isDisposed || typeof event.data !== 'string') {
        return;
      }
      const parsed = parseEventData(event.data, eventType);
      if (parsed) {
        callbacks.onEvent(parsed);
      }
    };

    for (const eventType of SUPPORTED_EVENTS) {
      source.addEventListener(
        eventType,
        handleNamedEvent(eventType) as EventListener,
      );
    }

    source.onmessage = (event: MessageEvent) => {
      if (isDisposed || typeof event.data !== 'string') {
        return;
      }
      const parsed = parseEventData(event.data, 'measurement.recorded');
      if (
        parsed &&
        (SUPPORTED_EVENTS as readonly string[]).includes(parsed.type)
      ) {
        callbacks.onEvent(parsed);
      }
    };

    source.onerror = () => {
      if (isDisposed) {
        return;
      }
      source.close();
      eventSource = null;
      callbacks.onStatusChange?.('disconnected');
      scheduleReconnect();
    };
  };

  void connect();

  return () => {
    isDisposed = true;
    clearRetryTimer();
    ticketAbortController?.abort();
    ticketAbortController = null;
    if (eventSource) {
      eventSource.close();
      eventSource = null;
    }
  };
}
