import { useEffect, useRef, useState } from 'react';
import { subscribeToMeasurementEvents } from '../api/events';
import type { LiveConnectionState, SseMeasurementEvent } from '../types/api';

export function useLiveMeasurements(
  onEvent: (event: SseMeasurementEvent) => void,
) {
  const [connectionState, setConnectionState] =
    useState<LiveConnectionState>('connecting');
  const onEventRef = useRef(onEvent);

  useEffect(() => {
    onEventRef.current = onEvent;
  }, [onEvent]);

  useEffect(() => {
    const unsubscribe = subscribeToMeasurementEvents({
      onEvent: (event) => onEventRef.current(event),
      onStatusChange: setConnectionState,
    });
    return unsubscribe;
  }, []);

  return { connectionState };
}
