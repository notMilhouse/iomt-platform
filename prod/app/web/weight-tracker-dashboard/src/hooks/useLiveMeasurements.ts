import { useEffect, useRef, useState } from 'react';
import { subscribeToMeasurementEvents } from '../api/events';
import type { LiveConnectionState, SseMeasurementEvent } from '../types/api';

export function useLiveMeasurements(
  onEvent: (event: SseMeasurementEvent) => void,
  enabled = true,
) {
  const [connectionState, setConnectionState] = useState<LiveConnectionState>(
    enabled ? 'connecting' : 'disconnected',
  );
  const onEventRef = useRef(onEvent);

  useEffect(() => {
    onEventRef.current = onEvent;
  }, [onEvent]);

  useEffect(() => {
    if (!enabled) {
      setConnectionState('disconnected');
      return;
    }

    const unsubscribe = subscribeToMeasurementEvents({
      onEvent: (event) => onEventRef.current(event),
      onStatusChange: setConnectionState,
    });
    return unsubscribe;
  }, [enabled]);

  return { connectionState };
}
