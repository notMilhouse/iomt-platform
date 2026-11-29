import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { formatApiErrorMessage, isAbortError } from '../api/client';
import {
  createProfile as apiCreateProfile,
  deleteProfile as apiDeleteProfile,
  listProfiles,
  updateProfile as apiUpdateProfile,
} from '../api/profiles';
import type { ProfileResponse } from '../types/api';

export function useProfiles() {
  const [profiles, setProfiles] = useState<ProfileResponse[]>([]);
  const [selectedProfileId, setSelectedProfileId] = useState<string | null>(null);
  const [isLoadingProfiles, setIsLoadingProfiles] = useState<boolean>(true);
  const [profilesError, setProfilesError] = useState<string | null>(null);
  const abortControllerRef = useRef<AbortController | null>(null);

  const refreshProfiles = useCallback(
    async (options?: { selectId?: string | null; silent?: boolean }) => {
      abortControllerRef.current?.abort();
      const controller = new AbortController();
      abortControllerRef.current = controller;

      if (!options?.silent) {
        setIsLoadingProfiles(true);
      }
      setProfilesError(null);

      try {
        const data = await listProfiles(controller.signal);
        setProfiles(data);
        setSelectedProfileId((currentId) => {
          if (options?.selectId !== undefined) {
            return options.selectId;
          }
          if (currentId && data.some((p) => p.id === currentId)) {
            return currentId;
          }
          return data[0]?.id ?? null;
        });
      } catch (error) {
        if (isAbortError(error)) {
          return;
        }
        setProfilesError(
          formatApiErrorMessage(error, 'Failed to load profiles.'),
        );
      } finally {
        if (abortControllerRef.current === controller) {
          setIsLoadingProfiles(false);
        }
      }
    },
    [],
  );

  useEffect(() => {
    void refreshProfiles();
    return () => {
      abortControllerRef.current?.abort();
    };
  }, [refreshProfiles]);

  const createProfile = useCallback(async (name: string): Promise<ProfileResponse> => {
    const created = await apiCreateProfile({ name: name.trim() });
    setProfiles((prev) => [...prev, created]);
    setSelectedProfileId(created.id);
    return created;
  }, []);

  const updateProfile = useCallback(
    async (profileId: string, name: string): Promise<ProfileResponse> => {
      const updated = await apiUpdateProfile(profileId, { name: name.trim() });
      setProfiles((prev) =>
        prev.map((item) => (item.id === profileId ? updated : item)),
      );
      return updated;
    },
    [],
  );

  const deleteProfile = useCallback(async (profileId: string): Promise<void> => {
    await apiDeleteProfile(profileId);
    setProfiles((prev) => {
      const remaining = prev.filter((item) => item.id !== profileId);
      setSelectedProfileId((currentId) =>
        currentId === profileId ? (remaining[0]?.id ?? null) : currentId,
      );
      return remaining;
    });
  }, []);

  const selectedProfile = useMemo(
    () => profiles.find((profile) => profile.id === selectedProfileId) ?? null,
    [profiles, selectedProfileId],
  );

  return {
    profiles,
    selectedProfileId,
    selectedProfile,
    setSelectedProfileId,
    isLoadingProfiles,
    profilesError,
    refreshProfiles,
    createProfile,
    updateProfile,
    deleteProfile,
  };
}
