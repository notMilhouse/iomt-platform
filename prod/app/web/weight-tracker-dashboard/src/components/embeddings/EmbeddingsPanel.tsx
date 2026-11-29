import { useState } from 'react';
import {
  AlertCircle,
  Camera,
  Loader2,
  RefreshCw,
  ScanFace,
  ShieldCheck,
  Trash2,
} from 'lucide-react';
import type { EmbeddingResponse, ProfileResponse } from '../../types/api';
import { formatDateTime } from '../../utils/dates';

export interface EmbeddingsPanelProps {
  profile: ProfileResponse;
  embeddings: EmbeddingResponse[];
  isLoading: boolean;
  error: string | null;
  onRetry: () => void;
  onOpenEnrollModal: () => void;
  onDeleteEmbedding: (embeddingId: string) => Promise<void>;
}

export function EmbeddingsPanel({
  profile,
  embeddings,
  isLoading,
  error,
  onRetry,
  onOpenEnrollModal,
  onDeleteEmbedding,
}: EmbeddingsPanelProps) {
  const [deletingId, setDeletingId] = useState<string | null>(null);

  const handleDelete = async (embeddingId: string) => {
    setDeletingId(embeddingId);
    try {
      await onDeleteEmbedding(embeddingId);
    } finally {
      setDeletingId(null);
    }
  };

  const countBadgeClass =
    embeddings.length >= 3
      ? 'bg-emerald-50 text-emerald-700 ring-emerald-200'
      : embeddings.length > 0
        ? 'bg-indigo-50 text-indigo-700 ring-indigo-200'
        : 'bg-amber-50 text-amber-700 ring-amber-200';

  return (
    <section
      aria-label="Enrolled face embeddings"
      className="flex flex-col rounded-2xl border border-slate-200 bg-white p-5 shadow-sm"
    >
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <div className="flex items-center gap-2">
            <ScanFace className="h-5 w-5 text-indigo-600" aria-hidden="true" />
            <h2 className="text-base font-semibold text-slate-900">
              Face Biometrics
            </h2>
            <span
              className={`inline-flex items-center rounded-full px-2.5 py-0.5 text-xs font-semibold ring-1 ring-inset ${countBadgeClass}`}
            >
              {embeddings.length}{' '}
              {embeddings.length === 1 ? 'embedding' : 'embeddings'}
            </span>
          </div>
          <p className="mt-1 text-xs text-slate-500">
            Recommended: enroll 3–5 clear photos across slight angles and lighting
            for reliable weigh-in identification.
          </p>
        </div>

        <button
          type="button"
          onClick={onOpenEnrollModal}
          className="inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 px-3 py-2 text-xs font-medium text-white shadow-sm transition-colors hover:bg-indigo-700 focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2"
        >
          <Camera className="h-3.5 w-3.5" aria-hidden="true" />
          Add Photos
        </button>
      </div>

      <div className="mt-4 flex-1">
        {isLoading ? (
          <div className="space-y-2.5" aria-busy="true">
            {[0, 1, 2].map((index) => (
              <div
                key={index}
                className="h-14 animate-pulse rounded-xl bg-slate-100"
              />
            ))}
          </div>
        ) : error ? (
          <div
            role="alert"
            className="flex flex-col items-center justify-center rounded-xl border border-rose-200 bg-rose-50/70 p-5 text-center"
          >
            <AlertCircle className="h-6 w-6 text-rose-500" aria-hidden="true" />
            <p className="mt-2 text-sm font-medium text-rose-900">{error}</p>
            <button
              type="button"
              onClick={onRetry}
              className="mt-3 inline-flex items-center gap-1.5 rounded-lg border border-rose-200 bg-white px-3 py-1.5 text-xs font-medium text-rose-700 hover:bg-rose-50"
            >
              <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
              Retry
            </button>
          </div>
        ) : embeddings.length === 0 ? (
          <div className="flex flex-col items-center justify-center rounded-xl border border-dashed border-slate-300 bg-slate-50/60 px-4 py-8 text-center">
            <ScanFace className="h-8 w-8 text-slate-400" aria-hidden="true" />
            <p className="mt-2 text-sm font-medium text-slate-700">
              No face embeddings enrolled for {profile.name}
            </p>
            <p className="mt-1 max-w-xs text-xs text-slate-500">
              Enroll reference photos so automated scale weigh-ins can identify
              this profile.
            </p>
            <button
              type="button"
              onClick={onOpenEnrollModal}
              className="mt-4 inline-flex items-center gap-1.5 rounded-xl border border-indigo-200 bg-white px-3.5 py-2 text-xs font-medium text-indigo-700 shadow-sm hover:bg-indigo-50"
            >
              <Camera className="h-3.5 w-3.5" aria-hidden="true" />
              Enroll First Photo
            </button>
          </div>
        ) : (
          <ul
            className="max-h-72 space-y-2 overflow-y-auto pr-1"
            aria-label={`Enrolled embeddings for ${profile.name}`}
          >
            {embeddings.map((embedding, index) => {
              const confidencePct =
                embedding.detectionConfidence !== null &&
                Number.isFinite(embedding.detectionConfidence)
                  ? `${Math.round(embedding.detectionConfidence * 100)}%`
                  : 'N/A';

              return (
                <li
                  key={embedding.id}
                  className="flex items-center justify-between gap-3 rounded-xl border border-slate-200/80 bg-slate-50/60 px-3.5 py-2.5 transition-colors hover:bg-slate-50"
                >
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="text-xs font-semibold text-slate-800">
                        Face Vector #{embeddings.length - index}
                      </span>
                      <span className="inline-flex items-center gap-1 rounded-md bg-emerald-50 px-1.5 py-0.5 text-[11px] font-medium text-emerald-700">
                        <ShieldCheck className="h-3 w-3" aria-hidden="true" />
                        {confidencePct} confidence
                      </span>
                    </div>
                    <div className="mt-1 flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] text-slate-500">
                      <span className="truncate font-mono">
                        {embedding.modelVersion}
                      </span>
                      <span>Enrolled {formatDateTime(embedding.createdAt)}</span>
                    </div>
                  </div>

                  <button
                    type="button"
                    onClick={() => void handleDelete(embedding.id)}
                    disabled={deletingId === embedding.id}
                    aria-label={`Delete face embedding enrolled on ${formatDateTime(
                      embedding.createdAt,
                    )}`}
                    className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-lg text-slate-400 transition-colors hover:bg-rose-50 hover:text-rose-600 focus:outline-none focus:ring-2 focus:ring-rose-500 disabled:opacity-50"
                  >
                    {deletingId === embedding.id ? (
                      <Loader2
                        className="h-4 w-4 animate-spin"
                        aria-hidden="true"
                      />
                    ) : (
                      <Trash2 className="h-4 w-4" aria-hidden="true" />
                    )}
                  </button>
                </li>
              );
            })}
          </ul>
        )}
      </div>
    </section>
  );
}
