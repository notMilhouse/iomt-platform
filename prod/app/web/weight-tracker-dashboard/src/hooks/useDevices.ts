import { useCallback, useEffect, useRef, useState } from 'react';
import { formatApiErrorMessage, isAbortError } from '../api/client';
import {
  listDevices,
  updateDevice as apiUpdateDevice,
} from '../api/devices';
import type {
  DeviceModuleResponse,
  UpdateDeviceRequest,
} from '../types/api';

export function useDevices(enabled = true) {
  const [devices, setDevices] = useState<DeviceModuleResponse[]>([]);
  const [isLoadingDevices, setIsLoadingDevices] = useState<boolean>(false);
  const [devicesError, setDevicesError] = useState<string | null>(null);
  const abortControllerRef = useRef<AbortController | null>(null);

  const refreshDevices = useCallback(
    async (options?: { silent?: boolean }) => {
      abortControllerRef.current?.abort();

      if (!enabled) {
        setDevices([]);
        setDevicesError(null);
        setIsLoadingDevices(false);
        return;
      }

      const controller = new AbortController();
      abortControllerRef.current = controller;

      if (!options?.silent) {
        setIsLoadingDevices(true);
      }
      setDevicesError(null);

      try {
        const data = await listDevices(controller.signal);
        setDevices(data);
      } catch (error) {
        if (isAbortError(error)) {
          return;
        }
        setDevicesError(
          formatApiErrorMessage(error, 'Failed to load registered devices.'),
        );
      } finally {
        if (abortControllerRef.current === controller) {
          setIsLoadingDevices(false);
        }
      }
    },
    [enabled],
  );

  useEffect(() => {
    void refreshDevices();
    return () => {
      abortControllerRef.current?.abort();
    };
  }, [refreshDevices]);

  const updateDevice = useCallback(
    async (
      deviceId: string,
      payload: UpdateDeviceRequest,
    ): Promise<DeviceModuleResponse> => {
      const updated = await apiUpdateDevice(deviceId, payload);
      setDevices((prev) =>
        prev.map((item) => (item.deviceId === deviceId ? updated : item)),
      );
      return updated;
    },
    [],
  );

  return {
    devices,
    isLoadingDevices,
    devicesError,
    refreshDevices,
    updateDevice,
  };
}
