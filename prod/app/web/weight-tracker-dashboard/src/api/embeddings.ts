import { apiRequest } from './client';
import type { EmbeddingResponse } from '../types/api';

export function listEmbeddings(
  profileId: string,
  signal?: AbortSignal,
): Promise<EmbeddingResponse[]> {
  return apiRequest<EmbeddingResponse[]>(
    `/profiles/${encodeURIComponent(profileId)}/embeddings`,
    { signal },
  );
}

export function enrollEmbedding(
  profileId: string,
  file: Blob,
  filename?: string,
): Promise<EmbeddingResponse> {
  const formData = new FormData();
  const resolvedName =
    filename || (file instanceof File ? file.name : 'capture.jpg');
  formData.append('file', file, resolvedName);

  return apiRequest<EmbeddingResponse>(
    `/profiles/${encodeURIComponent(profileId)}/embeddings`,
    {
      method: 'POST',
      body: formData,
    },
  );
}

export function deleteEmbedding(embeddingId: string): Promise<void> {
  return apiRequest<void>(`/embeddings/${encodeURIComponent(embeddingId)}`, {
    method: 'DELETE',
  });
}
