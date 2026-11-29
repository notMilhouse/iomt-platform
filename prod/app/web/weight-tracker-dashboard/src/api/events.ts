import { API_BASE_URL } from './client';
import type { LiveConnectionState, SseMeasurementEvent } from '../types/api';

export interface EventStreamCallbacks {
  onEvent: (event: SseMeasurementEvent) => void;
  onStatusChange?: (status: LiveConnectionState) => void;
}

const INITIAL_RETRY_MS = 2000;
const MAX_RETRY_MS = 30000;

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
 * Opens an EventSource connection to HubService SSE stream with exponential reconnect backoff.
 */
export function subscribeToMeasurementEvents(
  callbacks: EventStreamCallbacks,
): () => void {
  if (typeof EventSource === 'undefined') {
    callbacks.onStatusChange?.('disconnected');
    return () => {};
  }

  let eventSource: EventSource | null = null;
  let retryTimer: number | null = null;
  let retryDelayMs = INITIAL_RETRY_MS;
  let isDisposed = false;

  const streamUrl = `${API_BASE_URL}/events/stream`;

  const clearRetryTimer = () => {
    if (retryTimer !== null) {
      window.clearTimeout(retryTimer);
      retryTimer = null;
    }
  };

  const connect = () => {
    if (isDisposed) {
      return;
    }
    callbacks.onStatusChange?.('connecting');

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

    source.addEventListener(
      'measurement.recorded',
      handleNamedEvent('measurement.recorded') as EventListener,
    );
    source.addEventListener(
      'measurement.failed',
      handleNamedEvent('measurement.failed') as EventListener,
    );

    source.onmessage = (event: MessageEvent) => {
      if (isDisposed || typeof event.data !== 'string') {
        return;
      }
      const parsed = parseEventData(event.data, 'measurement.recorded');
      if (
        parsed &&
        (parsed.type === 'measurement.recorded' ||
          parsed.type === 'measurement.failed')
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

      clearRetryTimer();
      retryTimer = window.setTimeout(() => {
        retryDelayMs = Math.min(retryDelayMs * 2, MAX_RETRY_MS);
        connect();
      }, retryDelayMs);
    };
  };

  connect();

  return () => {
    isDisposed = true;
    clearRetryTimer();
    if (eventSource) {
      eventSource.close();
      eventSource = null;
    }
  };
}
