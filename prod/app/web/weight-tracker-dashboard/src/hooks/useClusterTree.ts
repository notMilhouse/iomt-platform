import { useCallback, useEffect, useRef, useState } from 'react';
import { formatApiErrorMessage, isAbortError } from '../api/client';
import { getClusterTree } from '../api/devices';
import type { ClusterTreeNodeResponse } from '../types/api';

export function useClusterTree(enabled = true) {
  const [tree, setTree] = useState<ClusterTreeNodeResponse[]>([]);
  const [isLoadingTree, setIsLoadingTree] = useState<boolean>(false);
  const [treeError, setTreeError] = useState<string | null>(null);
  const abortControllerRef = useRef<AbortController | null>(null);

  const refreshTree = useCallback(
    async (options?: { silent?: boolean }) => {
      abortControllerRef.current?.abort();

      if (!enabled) {
        setTree([]);
        setTreeError(null);
        setIsLoadingTree(false);
        return;
      }

      const controller = new AbortController();
      abortControllerRef.current = controller;

      if (!options?.silent) {
        setIsLoadingTree(true);
      }
      setTreeError(null);

      try {
        const data = await getClusterTree(controller.signal);
        setTree(data);
      } catch (error) {
        if (isAbortError(error)) {
          return;
        }
        setTreeError(
          formatApiErrorMessage(error, 'Failed to load topology tree.'),
        );
      } finally {
        if (abortControllerRef.current === controller) {
          setIsLoadingTree(false);
        }
      }
    },
    [enabled],
  );

  useEffect(() => {
    void refreshTree();
    return () => {
      abortControllerRef.current?.abort();
    };
  }, [refreshTree]);

  return {
    tree,
    isLoadingTree,
    treeError,
    refreshTree,
  };
}
