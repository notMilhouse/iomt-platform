import { useCallback, useEffect, useRef, useState } from 'react';
import { formatApiErrorMessage, isAbortError } from '../api/client';
import {
  deleteEmbedding as apiDeleteEmbedding,
  enrollEmbedding,
  listEmbeddings,
} from '../api/embeddings';
import type { EmbeddingResponse } from '../types/api';
import { toTimestampMs } from '../utils/dates';

function sortNewestFirst(items: EmbeddingResponse[]): EmbeddingResponse[] {
  return [...items].sort(
    (a, b) => toTimestampMs(b.createdAt) - toTimestampMs(a.createdAt),
  );
}

export function useEmbeddings(profileId: string | null) {
  const [embeddings, setEmbeddings] = useState<EmbeddingResponse[]>([]);
  const [isLoadingEmbeddings, setIsLoadingEmbeddings] =
    useState<boolean>(false);
  const [embeddingsError, setEmbeddingsError] = useState<string | null>(null);
  const abortControllerRef = useRef<AbortController | null>(null);
  const latestProfileIdRef = useRef<string | null>(profileId);
  latestProfileIdRef.current = profileId;

  const refreshEmbeddings = useCallback(
    async (options?: { profileId?: string | null; silent?: boolean }) => {
      abortControllerRef.current?.abort();

      const targetProfileId =
        options?.profileId !== undefined
          ? options.profileId
          : latestProfileIdRef.current;

      if (!targetProfileId) {
        setEmbeddings([]);
        setEmbeddingsError(null);
        setIsLoadingEmbeddings(false);
        return;
      }

      const controller = new AbortController();
      abortControllerRef.current = controller;

      if (!options?.silent) {
        setIsLoadingEmbeddings(true);
      }
      setEmbeddingsError(null);

      try {
        const data = await listEmbeddings(targetProfileId, controller.signal);
        if (latestProfileIdRef.current === targetProfileId) {
          setEmbeddings(sortNewestFirst(data));
        }
      } catch (error) {
        if (isAbortError(error)) {
          return;
        }
        setEmbeddingsError(
          formatApiErrorMessage(error, 'Failed to load enrolled face embeddings.'),
        );
      } finally {
        if (abortControllerRef.current === controller) {
          setIsLoadingEmbeddings(false);
        }
      }
    },
    [],
  );

  useEffect(() => {
    void refreshEmbeddings({ profileId });
    return () => {
      abortControllerRef.current?.abort();
    };
  }, [profileId, refreshEmbeddings]);

  const enrollPhoto = useCallback(
    async (
      targetProfileId: string,
      file: Blob,
      filename?: string,
    ): Promise<EmbeddingResponse> => {
      const created = await enrollEmbedding(targetProfileId, file, filename);
      if (targetProfileId === latestProfileIdRef.current) {
        setEmbeddings((prev) =>
          sortNewestFirst([
            created,
            ...prev.filter((item) => item.id !== created.id),
          ]),
        );
      }
      return created;
    },
    [],
  );

  const deleteEmbedding = useCallback(
    async (embeddingId: string): Promise<void> => {
      await apiDeleteEmbedding(embeddingId);
      setEmbeddings((prev) => prev.filter((item) => item.id !== embeddingId));
    },
    [],
  );

  return {
    embeddings,
    isLoadingEmbeddings,
    embeddingsError,
    refreshEmbeddings,
    enrollPhoto,
    deleteEmbedding,
  };
}
