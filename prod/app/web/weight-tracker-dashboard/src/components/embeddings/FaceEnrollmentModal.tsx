import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type ChangeEvent,
  type DragEvent,
} from 'react';
import {
  AlertCircle,
  Camera,
  CheckCircle2,
  Loader2,
  RefreshCw,
  Upload,
  VideoOff,
  X,
} from 'lucide-react';
import { formatApiErrorMessage } from '../../api/client';
import type { EmbeddingResponse, ProfileResponse } from '../../types/api';
import { formatFileSize, validateEnrollmentImage } from '../../utils/files';
import { Modal } from '../common/Modal';

type EnrollmentTab = 'upload' | 'webcam';
type UploadItemStatus = 'pending' | 'uploading' | 'enrolled' | 'error';

interface UploadQueueItem {
  id: string;
  file: File;
  previewUrl: string;
  status: UploadItemStatus;
  error?: string;
}

export interface FaceEnrollmentModalProps {
  profile: ProfileResponse | null;
  onClose: () => void;
  onEnrollPhoto: (
    profileId: string,
    file: Blob,
    filename?: string,
  ) => Promise<EmbeddingResponse>;
  onEnrolled: (count: number) => void;
}

export function FaceEnrollmentModal({
  profile,
  onClose,
  onEnrollPhoto,
  onEnrolled,
}: FaceEnrollmentModalProps) {
  const [activeTab, setActiveTab] = useState<EnrollmentTab>('upload');
  const [items, setItems] = useState<UploadQueueItem[]>([]);
  const [isDragging, setIsDragging] = useState(false);
  const [isUploading, setIsUploading] = useState(false);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const previewUrlsRef = useRef<Set<string>>(new Set());

  // Webcam state
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const streamRef = useRef<MediaStream | null>(null);
  const [cameraState, setCameraState] = useState<
    'idle' | 'starting' | 'ready' | 'error'
  >('idle');
  const [cameraError, setCameraError] = useState<string | null>(null);
  const [capturedBlob, setCapturedBlob] = useState<Blob | null>(null);
  const [capturedPreviewUrl, setCapturedPreviewUrl] = useState<string | null>(
    null,
  );
  const [webcamUploadStatus, setWebcamUploadStatus] = useState<
    'idle' | 'uploading' | 'enrolled' | 'error'
  >('idle');
  const [webcamUploadError, setWebcamUploadError] = useState<string | null>(
    null,
  );

  const stopCamera = useCallback(() => {
    if (streamRef.current) {
      streamRef.current.getTracks().forEach((track) => track.stop());
      streamRef.current = null;
    }
    if (videoRef.current) {
      videoRef.current.srcObject = null;
    }
    setCameraState('idle');
  }, []);

  const clearCapturedPreview = useCallback(() => {
    setCapturedPreviewUrl((prev) => {
      if (prev) {
        URL.revokeObjectURL(prev);
        previewUrlsRef.current.delete(prev);
      }
      return null;
    });
    setCapturedBlob(null);
    setWebcamUploadStatus('idle');
    setWebcamUploadError(null);
  }, []);

  const revokeAllPreviews = useCallback(() => {
    previewUrlsRef.current.forEach((url) => URL.revokeObjectURL(url));
    previewUrlsRef.current.clear();
  }, []);

  const startCamera = useCallback(async () => {
    if (
      typeof navigator === 'undefined' ||
      !navigator.mediaDevices ||
      typeof navigator.mediaDevices.getUserMedia !== 'function'
    ) {
      setCameraState('error');
      setCameraError(
        'Webcam access is not supported in this browser or context (HTTPS or localhost is required).',
      );
      return;
    }

    stopCamera();
    setCameraState('starting');
    setCameraError(null);

    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        video: {
          facingMode: 'user',
          width: { ideal: 640 },
          height: { ideal: 480 },
        },
        audio: false,
      });
      streamRef.current = stream;
      if (videoRef.current) {
        videoRef.current.srcObject = stream;
      }
      setCameraState('ready');
    } catch (err) {
      setCameraState('error');
      setCameraError(
        err instanceof Error
          ? err.message
          : 'Unable to access webcam. Check browser camera permissions.',
      );
    }
  }, [stopCamera]);

  useEffect(() => {
    if (!profile) {
      stopCamera();
      revokeAllPreviews();
      setActiveTab('upload');
      setItems([]);
      setIsDragging(false);
      setIsUploading(false);
      setCapturedBlob(null);
      setCapturedPreviewUrl(null);
      setWebcamUploadStatus('idle');
      setWebcamUploadError(null);
      setCameraError(null);
      return;
    }
  }, [profile, stopCamera, revokeAllPreviews]);

  useEffect(() => {
    if (profile && activeTab === 'webcam' && !capturedBlob) {
      void startCamera();
    } else {
      stopCamera();
    }
    return () => {
      stopCamera();
    };
  }, [profile, activeTab, capturedBlob, startCamera, stopCamera]);

  useEffect(() => {
    return () => {
      stopCamera();
      revokeAllPreviews();
    };
  }, [stopCamera, revokeAllPreviews]);

  const enqueueFiles = (fileList: File[]) => {
    if (fileList.length === 0) {
      return;
    }
    const nextItems: UploadQueueItem[] = fileList.map((file) => {
      const validation = validateEnrollmentImage(file);
      const previewUrl = URL.createObjectURL(file);
      previewUrlsRef.current.add(previewUrl);
      return {
        id: `${file.name}-${file.size}-${Math.random().toString(36).slice(2, 8)}`,
        file,
        previewUrl,
        status: validation.valid ? 'pending' : 'error',
        error: validation.error,
      };
    });
    setItems((prev) => [...prev, ...nextItems]);
  };

  const handleFileInput = (event: ChangeEvent<HTMLInputElement>) => {
    enqueueFiles(Array.from(event.target.files ?? []));
    if (fileInputRef.current) {
      fileInputRef.current.value = '';
    }
  };

  const handleDrop = (event: DragEvent<HTMLDivElement>) => {
    event.preventDefault();
    setIsDragging(false);
    if (isUploading) {
      return;
    }
    enqueueFiles(Array.from(event.dataTransfer.files ?? []));
  };

  const handleRemoveItem = (itemId: string) => {
    setItems((prev) => {
      const target = prev.find((item) => item.id === itemId);
      if (target) {
        URL.revokeObjectURL(target.previewUrl);
        previewUrlsRef.current.delete(target.previewUrl);
      }
      return prev.filter((item) => item.id !== itemId);
    });
  };

  const handleUploadQueue = async () => {
    if (!profile) {
      return;
    }
    const queue = items.filter(
      (item) =>
        item.status === 'pending' ||
        (item.status === 'error' && validateEnrollmentImage(item.file).valid),
    );
    if (queue.length === 0) {
      return;
    }

    setIsUploading(true);
    let enrolledCount = 0;

    for (const item of queue) {
      setItems((prev) =>
        prev.map((entry) =>
          entry.id === item.id
            ? { ...entry, status: 'uploading', error: undefined }
            : entry,
        ),
      );

      try {
        await onEnrollPhoto(profile.id, item.file, item.file.name);
        enrolledCount += 1;
        setItems((prev) =>
          prev.map((entry) =>
            entry.id === item.id
              ? { ...entry, status: 'enrolled', error: undefined }
              : entry,
          ),
        );
      } catch (err) {
        setItems((prev) =>
          prev.map((entry) =>
            entry.id === item.id
              ? {
                  ...entry,
                  status: 'error',
                  error: formatApiErrorMessage(
                    err,
                    'Failed to enroll face photo.',
                  ),
                }
              : entry,
          ),
        );
      }
    }

    setIsUploading(false);
    if (enrolledCount > 0) {
      onEnrolled(enrolledCount);
    }
  };

  const handleCaptureSnapshot = () => {
    const video = videoRef.current;
    if (!video || video.videoWidth === 0 || video.videoHeight === 0) {
      setCameraError('Camera stream is not ready yet. Please wait a moment.');
      return;
    }

    const canvas = document.createElement('canvas');
    canvas.width = video.videoWidth;
    canvas.height = video.videoHeight;
    const ctx = canvas.getContext('2d');
    if (!ctx) {
      setCameraError('Unable to initialize canvas for snapshot capture.');
      return;
    }

    ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
    canvas.toBlob(
      (blob) => {
        if (!blob) {
          setCameraError('Failed to encode webcam snapshot.');
          return;
        }
        const previewUrl = URL.createObjectURL(blob);
        previewUrlsRef.current.add(previewUrl);
        setCapturedBlob(blob);
        setCapturedPreviewUrl(previewUrl);
        setWebcamUploadStatus('idle');
        setWebcamUploadError(null);
        stopCamera();
      },
      'image/jpeg',
      0.92,
    );
  };

  const handleEnrollSnapshot = async () => {
    if (!profile || !capturedBlob) {
      return;
    }

    setWebcamUploadStatus('uploading');
    setWebcamUploadError(null);

    try {
      const filename = `webcam-capture-${Date.now()}.jpg`;
      await onEnrollPhoto(profile.id, capturedBlob, filename);
      setWebcamUploadStatus('enrolled');
      onEnrolled(1);
    } catch (err) {
      setWebcamUploadStatus('error');
      setWebcamUploadError(
        formatApiErrorMessage(err, 'Failed to enroll webcam snapshot.'),
      );
    }
  };

  const pendingValidCount = items.filter(
    (item) =>
      item.status === 'pending' ||
      (item.status === 'error' && validateEnrollmentImage(item.file).valid),
  ).length;

  return (
    <Modal
      isOpen={Boolean(profile)}
      onClose={onClose}
      title={`Enroll Faces — ${profile?.name ?? ''}`}
      description="Upload 3–5 clear front-facing photos or capture directly from your webcam."
      maxWidthClassName="max-w-xl"
      preventClose={isUploading || webcamUploadStatus === 'uploading'}
    >
      <div className="space-y-5">
        <div
          role="tablist"
          aria-label="Face enrollment method"
          className="grid grid-cols-2 gap-1 rounded-xl bg-slate-100 p-1"
        >
          <button
            type="button"
            role="tab"
            aria-selected={activeTab === 'upload'}
            onClick={() => setActiveTab('upload')}
            disabled={isUploading || webcamUploadStatus === 'uploading'}
            className={`inline-flex items-center justify-center gap-2 rounded-lg px-3 py-2 text-sm font-medium transition-all focus:outline-none focus:ring-2 focus:ring-indigo-500 ${
              activeTab === 'upload'
                ? 'bg-white text-indigo-700 shadow-sm'
                : 'text-slate-600 hover:text-slate-900'
            }`}
          >
            <Upload className="h-4 w-4" aria-hidden="true" />
            Upload Photos
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={activeTab === 'webcam'}
            onClick={() => setActiveTab('webcam')}
            disabled={isUploading || webcamUploadStatus === 'uploading'}
            className={`inline-flex items-center justify-center gap-2 rounded-lg px-3 py-2 text-sm font-medium transition-all focus:outline-none focus:ring-2 focus:ring-indigo-500 ${
              activeTab === 'webcam'
                ? 'bg-white text-indigo-700 shadow-sm'
                : 'text-slate-600 hover:text-slate-900'
            }`}
          >
            <Camera className="h-4 w-4" aria-hidden="true" />
            Webcam Capture
          </button>
        </div>

        {activeTab === 'upload' ? (
          <div className="space-y-4">
            <div
              onDragOver={(event) => {
                event.preventDefault();
                setIsDragging(true);
              }}
              onDragLeave={() => setIsDragging(false)}
              onDrop={handleDrop}
              className={`rounded-2xl border-2 border-dashed p-6 text-center transition-colors ${
                isDragging
                  ? 'border-indigo-500 bg-indigo-50/70'
                  : 'border-slate-300 bg-slate-50/70 hover:border-indigo-400'
              }`}
            >
              <Upload
                className="mx-auto h-8 w-8 text-indigo-500"
                aria-hidden="true"
              />
              <p className="mt-2 text-sm font-medium text-slate-800">
                Drag and drop face photos here
              </p>
              <p className="mt-1 text-xs text-slate-500">
                JPEG, PNG, or WebP up to 10 MB per image
              </p>
              <label
                htmlFor="face-enrollment-file-input"
                className="mt-4 inline-flex cursor-pointer items-center gap-2 rounded-xl border border-indigo-200 bg-white px-4 py-2 text-sm font-medium text-indigo-700 shadow-sm transition-colors hover:bg-indigo-50"
              >
                Choose Photos
                <input
                  ref={fileInputRef}
                  id="face-enrollment-file-input"
                  type="file"
                  accept="image/jpeg,image/png,image/webp"
                  multiple
                  disabled={isUploading}
                  onChange={handleFileInput}
                  className="sr-only"
                />
              </label>
            </div>

            {items.length > 0 && (
              <ul
                className="max-h-60 space-y-2 overflow-y-auto pr-1"
                aria-label="Face photo upload queue"
              >
                {items.map((item) => (
                  <li
                    key={item.id}
                    className="flex items-center gap-3 rounded-xl border border-slate-200 bg-white p-2.5"
                  >
                    <img
                      src={item.previewUrl}
                      alt={item.file.name}
                      className="h-12 w-12 shrink-0 rounded-lg object-cover ring-1 ring-slate-200"
                    />
                    <div className="min-w-0 flex-1">
                      <p className="truncate text-xs font-semibold text-slate-800">
                        {item.file.name}
                      </p>
                      <p className="text-[11px] text-slate-500">
                        {formatFileSize(item.file.size)}
                      </p>
                      {item.status === 'pending' && (
                        <p className="mt-0.5 text-xs text-slate-500">
                          Ready to enroll
                        </p>
                      )}
                      {item.status === 'uploading' && (
                        <p className="mt-0.5 inline-flex items-center gap-1 text-xs font-medium text-indigo-600">
                          <Loader2
                            className="h-3.5 w-3.5 animate-spin"
                            aria-hidden="true"
                          />
                          Extracting face embedding...
                        </p>
                      )}
                      {item.status === 'enrolled' && (
                        <p className="mt-0.5 inline-flex items-center gap-1 text-xs font-medium text-emerald-600">
                          <CheckCircle2
                            className="h-3.5 w-3.5"
                            aria-hidden="true"
                          />
                          Enrolled successfully
                        </p>
                      )}
                      {item.status === 'error' && item.error && (
                        <p
                          role="alert"
                          className="mt-0.5 inline-flex items-start gap-1 text-xs font-medium text-rose-600"
                        >
                          <AlertCircle
                            className="mt-0.5 h-3.5 w-3.5 shrink-0"
                            aria-hidden="true"
                          />
                          <span>{item.error}</span>
                        </p>
                      )}
                    </div>
                    {item.status !== 'uploading' && (
                      <button
                        type="button"
                        onClick={() => handleRemoveItem(item.id)}
                        aria-label={`Remove ${item.file.name}`}
                        className="rounded-lg p-1 text-slate-400 hover:bg-slate-100 hover:text-slate-600 focus:outline-none focus:ring-2 focus:ring-indigo-500"
                      >
                        <X className="h-4 w-4" aria-hidden="true" />
                      </button>
                    )}
                  </li>
                ))}
              </ul>
            )}

            <div className="flex items-center justify-end gap-2.5 border-t border-slate-100 pt-4">
              <button
                type="button"
                onClick={onClose}
                disabled={isUploading}
                className="rounded-xl border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 focus:outline-none focus:ring-2 focus:ring-indigo-500 disabled:opacity-50"
              >
                Close
              </button>
              <button
                type="button"
                onClick={handleUploadQueue}
                disabled={isUploading || pendingValidCount === 0}
                className="inline-flex items-center gap-2 rounded-xl bg-indigo-600 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-indigo-700 focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-50"
              >
                {isUploading && (
                  <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
                )}
                Enroll{' '}
                {pendingValidCount > 0
                  ? `${pendingValidCount} ${pendingValidCount === 1 ? 'Photo' : 'Photos'}`
                  : 'Photos'}
              </button>
            </div>
          </div>
        ) : (
          <div className="space-y-4">
            <div className="relative overflow-hidden rounded-2xl border border-slate-200 bg-slate-900 aspect-video flex items-center justify-center">
              {capturedPreviewUrl ? (
                <img
                  src={capturedPreviewUrl}
                  alt="Captured webcam snapshot"
                  className="h-full w-full object-cover"
                />
              ) : cameraState === 'error' ? (
                <div className="flex flex-col items-center justify-center px-6 text-center text-slate-200">
                  <VideoOff className="h-9 w-9 text-rose-400" aria-hidden="true" />
                  <p className="mt-2 text-sm font-medium">Camera unavailable</p>
                  <p className="mt-1 text-xs text-slate-400">{cameraError}</p>
                  <button
                    type="button"
                    onClick={() => void startCamera()}
                    className="mt-4 inline-flex items-center gap-1.5 rounded-lg bg-indigo-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-indigo-700"
                  >
                    <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
                    Retry Camera
                  </button>
                </div>
              ) : (
                <>
                  <video
                    ref={videoRef}
                    autoPlay
                    playsInline
                    muted
                    className="h-full w-full object-cover"
                  />
                  {cameraState === 'starting' && (
                    <div className="absolute inset-0 flex items-center justify-center bg-slate-900/70 text-white">
                      <Loader2
                        className="h-6 w-6 animate-spin"
                        aria-hidden="true"
                      />
                      <span className="ml-2 text-sm">Starting camera...</span>
                    </div>
                  )}
                </>
              )}
            </div>

            {webcamUploadStatus === 'enrolled' && (
              <div className="flex items-center gap-2 rounded-xl border border-emerald-200 bg-emerald-50 p-3 text-xs font-medium text-emerald-800">
                <CheckCircle2 className="h-4 w-4 shrink-0" aria-hidden="true" />
                <span>
                  Snapshot enrolled successfully. Capture another angle or close
                  this modal.
                </span>
              </div>
            )}

            {webcamUploadStatus === 'error' && webcamUploadError && (
              <div
                role="alert"
                className="flex items-start gap-2 rounded-xl border border-rose-200 bg-rose-50 p-3 text-xs font-medium text-rose-700"
              >
                <AlertCircle
                  className="mt-0.5 h-4 w-4 shrink-0"
                  aria-hidden="true"
                />
                <span>{webcamUploadError}</span>
              </div>
            )}

            <div className="flex flex-wrap items-center justify-end gap-2.5 border-t border-slate-100 pt-4">
              <button
                type="button"
                onClick={onClose}
                disabled={webcamUploadStatus === 'uploading'}
                className="rounded-xl border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 focus:outline-none focus:ring-2 focus:ring-indigo-500 disabled:opacity-50"
              >
                Close
              </button>

              {capturedBlob ? (
                <>
                  <button
                    type="button"
                    onClick={clearCapturedPreview}
                    disabled={webcamUploadStatus === 'uploading'}
                    className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50"
                  >
                    <RefreshCw className="h-4 w-4" aria-hidden="true" />
                    {webcamUploadStatus === 'enrolled'
                      ? 'Capture Another'
                      : 'Retake'}
                  </button>
                  {webcamUploadStatus !== 'enrolled' && (
                    <button
                      type="button"
                      onClick={() => void handleEnrollSnapshot()}
                      disabled={webcamUploadStatus === 'uploading'}
                      className="inline-flex items-center gap-2 rounded-xl bg-indigo-600 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-indigo-700 focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2 disabled:opacity-60"
                    >
                      {webcamUploadStatus === 'uploading' && (
                        <Loader2
                          className="h-4 w-4 animate-spin"
                          aria-hidden="true"
                        />
                      )}
                      Enroll Snapshot
                    </button>
                  )}
                </>
              ) : (
                <button
                  type="button"
                  onClick={handleCaptureSnapshot}
                  disabled={cameraState !== 'ready'}
                  className="inline-flex items-center gap-2 rounded-xl bg-indigo-600 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-indigo-700 focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2 disabled:cursor-not-allowed disabled:opacity-50"
                >
                  <Camera className="h-4 w-4" aria-hidden="true" />
                  Capture Snapshot
                </button>
              )}
            </div>
          </div>
        )}
      </div>
    </Modal>
  );
}
