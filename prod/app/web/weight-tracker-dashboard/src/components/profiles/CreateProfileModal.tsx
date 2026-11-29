import {
  useEffect,
  useRef,
  useState,
  type ChangeEvent,
  type FormEvent,
} from 'react';
import {
  AlertCircle,
  CheckCircle2,
  ImagePlus,
  Loader2,
  X,
} from 'lucide-react';
import { formatApiErrorMessage } from '../../api/client';
import type { EmbeddingResponse, ProfileResponse } from '../../types/api';
import { formatFileSize, validateEnrollmentImage } from '../../utils/files';
import { Modal } from '../common/Modal';

type PhotoItemStatus = 'pending' | 'uploading' | 'enrolled' | 'error';

interface QueuedPhoto {
  id: string;
  file: File;
  previewUrl: string;
  status: PhotoItemStatus;
  error?: string;
}

export interface CreateProfileModalProps {
  isOpen: boolean;
  onClose: () => void;
  onCreateProfile: (name: string) => Promise<ProfileResponse>;
  onEnrollPhoto: (
    profileId: string,
    file: Blob,
    filename?: string,
  ) => Promise<EmbeddingResponse>;
  onComplete: (profile: ProfileResponse, enrolledCount: number) => void;
}

export function CreateProfileModal({
  isOpen,
  onClose,
  onCreateProfile,
  onEnrollPhoto,
  onComplete,
}: CreateProfileModalProps) {
  const [name, setName] = useState('');
  const [nameError, setNameError] = useState<string | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [photos, setPhotos] = useState<QueuedPhoto[]>([]);
  const [createdProfile, setCreatedProfile] = useState<ProfileResponse | null>(
    null,
  );
  const [isSubmitting, setIsSubmitting] = useState(false);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const previewUrlsRef = useRef<Set<string>>(new Set());

  const revokeAllPreviews = () => {
    previewUrlsRef.current.forEach((url) => URL.revokeObjectURL(url));
    previewUrlsRef.current.clear();
  };

  useEffect(() => {
    if (!isOpen) {
      revokeAllPreviews();
      setName('');
      setNameError(null);
      setSubmitError(null);
      setPhotos([]);
      setCreatedProfile(null);
      setIsSubmitting(false);
    }
  }, [isOpen]);

  useEffect(() => {
    return () => {
      revokeAllPreviews();
    };
  }, []);

  const handleFileChange = (event: ChangeEvent<HTMLInputElement>) => {
    const selectedFiles = Array.from(event.target.files ?? []);
    if (selectedFiles.length === 0) {
      return;
    }

    const nextItems: QueuedPhoto[] = selectedFiles.map((file) => {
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

    setPhotos((prev) => [...prev, ...nextItems]);
    if (fileInputRef.current) {
      fileInputRef.current.value = '';
    }
  };

  const handleRemovePhoto = (photoId: string) => {
    setPhotos((prev) => {
      const target = prev.find((p) => p.id === photoId);
      if (target) {
        URL.revokeObjectURL(target.previewUrl);
        previewUrlsRef.current.delete(target.previewUrl);
      }
      return prev.filter((p) => p.id !== photoId);
    });
  };

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setSubmitError(null);

    const trimmedName = name.trim();
    if (!createdProfile) {
      if (!trimmedName) {
        setNameError('Profile name is required.');
        return;
      }
      if (trimmedName.length > 100) {
        setNameError('Profile name must be 100 characters or fewer.');
        return;
      }
    }
    setNameError(null);
    setIsSubmitting(true);

    try {
      let profile = createdProfile;
      if (!profile) {
        profile = await onCreateProfile(trimmedName);
        setCreatedProfile(profile);
      }

      const uploadablePhotos = photos.filter(
        (photo) => photo.status === 'pending' || photo.status === 'error',
      );

      if (uploadablePhotos.length === 0) {
        const totalEnrolled = photos.filter(
          (photo) => photo.status === 'enrolled',
        ).length;
        onComplete(profile, totalEnrolled);
        onClose();
        return;
      }

      let newlyEnrolled = 0;
      let failureCount = 0;

      for (const item of uploadablePhotos) {
        const validation = validateEnrollmentImage(item.file);
        if (!validation.valid) {
          failureCount += 1;
          setPhotos((prev) =>
            prev.map((p) =>
              p.id === item.id
                ? { ...p, status: 'error', error: validation.error }
                : p,
            ),
          );
          continue;
        }

        setPhotos((prev) =>
          prev.map((p) =>
            p.id === item.id ? { ...p, status: 'uploading', error: undefined } : p,
          ),
        );

        try {
          await onEnrollPhoto(profile.id, item.file, item.file.name);
          newlyEnrolled += 1;
          setPhotos((prev) =>
            prev.map((p) =>
              p.id === item.id ? { ...p, status: 'enrolled', error: undefined } : p,
            ),
          );
        } catch (uploadError) {
          failureCount += 1;
          setPhotos((prev) =>
            prev.map((p) =>
              p.id === item.id
                ? {
                    ...p,
                    status: 'error',
                    error: formatApiErrorMessage(
                      uploadError,
                      'Failed to enroll face photo.',
                    ),
                  }
                : p,
            ),
          );
        }
      }

      const alreadyEnrolled = photos.filter(
        (photo) => photo.status === 'enrolled',
      ).length;
      const totalEnrolled = alreadyEnrolled + newlyEnrolled;

      onComplete(profile, totalEnrolled);

      if (failureCount === 0) {
        onClose();
      } else {
        setSubmitError(
          `Profile "${profile.name}" was created, but ${failureCount} photo${
            failureCount === 1 ? '' : 's'
          } could not be enrolled. You can remove failed photos, add new ones, or finish now.`,
        );
      }
    } catch (error) {
      setSubmitError(
        formatApiErrorMessage(error, 'Unable to create profile.'),
      );
    } finally {
      setIsSubmitting(false);
    }
  };

  const hasRetryablePhotos = photos.some(
    (p) => p.status === 'pending' || p.status === 'error',
  );

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      title={createdProfile ? 'Complete Face Enrollment' : 'Create New Profile'}
      description={
        createdProfile
          ? `Profile "${createdProfile.name}" is saved. Retry failed photos or finish.`
          : 'Enter a profile name and optionally attach 3–5 clear face photos for automatic identification.'
      }
      preventClose={isSubmitting}
    >
      <form onSubmit={handleSubmit} className="space-y-5" noValidate>
        <div>
          <label
            htmlFor="create-profile-name"
            className="block text-sm font-medium text-slate-700"
          >
            Profile Name <span className="text-rose-500">*</span>
          </label>
          <input
            id="create-profile-name"
            type="text"
            value={name}
            onChange={(event) => {
              setName(event.target.value);
              if (nameError) {
                setNameError(null);
              }
            }}
            maxLength={100}
            required
            disabled={isSubmitting || Boolean(createdProfile)}
            placeholder="e.g., Gabriel"
            className="mt-1.5 block w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm text-slate-900 placeholder:text-slate-400 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 disabled:bg-slate-100 disabled:text-slate-500"
          />
          {nameError && (
            <p className="mt-1.5 text-xs font-medium text-rose-600">
              {nameError}
            </p>
          )}
        </div>

        <div>
          <div className="flex items-center justify-between">
            <label
              htmlFor="create-profile-photos"
              className="block text-sm font-medium text-slate-700"
            >
              Reference Face Photos (optional)
            </label>
            <span className="text-xs text-slate-500">
              JPEG, PNG, or WebP · Max 10 MB
            </span>
          </div>

          <div className="mt-2">
            <label
              htmlFor="create-profile-photos"
              className={`flex cursor-pointer flex-col items-center justify-center rounded-xl border-2 border-dashed border-slate-300 bg-slate-50/70 px-4 py-5 text-center transition-colors hover:border-indigo-400 hover:bg-indigo-50/40 ${
                isSubmitting ? 'pointer-events-none opacity-60' : ''
              }`}
            >
              <ImagePlus
                className="h-7 w-7 text-indigo-500"
                aria-hidden="true"
              />
              <span className="mt-2 text-sm font-medium text-slate-700">
                Select one or more photos
              </span>
              <span className="mt-0.5 text-xs text-slate-500">
                Recommended: 3–5 front-facing photos with varied lighting
              </span>
              <input
                ref={fileInputRef}
                id="create-profile-photos"
                type="file"
                accept="image/jpeg,image/png,image/webp"
                multiple
                disabled={isSubmitting}
                onChange={handleFileChange}
                className="sr-only"
              />
            </label>
          </div>

          {photos.length > 0 && (
            <ul className="mt-3 space-y-2" aria-label="Selected enrollment photos">
              {photos.map((photo) => (
                <li
                  key={photo.id}
                  className="flex items-center gap-3 rounded-xl border border-slate-200 bg-white p-2.5"
                >
                  <img
                    src={photo.previewUrl}
                    alt={photo.file.name}
                    className="h-11 w-11 shrink-0 rounded-lg object-cover ring-1 ring-slate-200"
                  />
                  <div className="min-w-0 flex-1">
                    <p className="truncate text-xs font-medium text-slate-800">
                      {photo.file.name}
                    </p>
                    <p className="text-[11px] text-slate-500">
                      {formatFileSize(photo.file.size)}
                    </p>
                    {photo.status === 'uploading' && (
                      <p className="mt-0.5 inline-flex items-center gap-1 text-xs font-medium text-indigo-600">
                        <Loader2
                          className="h-3.5 w-3.5 animate-spin"
                          aria-hidden="true"
                        />
                        Uploading...
                      </p>
                    )}
                    {photo.status === 'enrolled' && (
                      <p className="mt-0.5 inline-flex items-center gap-1 text-xs font-medium text-emerald-600">
                        <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
                        Enrolled
                      </p>
                    )}
                    {photo.status === 'error' && photo.error && (
                      <p className="mt-0.5 inline-flex items-start gap-1 text-xs font-medium text-rose-600">
                        <AlertCircle
                          className="mt-0.5 h-3.5 w-3.5 shrink-0"
                          aria-hidden="true"
                        />
                        <span>{photo.error}</span>
                      </p>
                    )}
                  </div>
                  {photo.status !== 'uploading' && photo.status !== 'enrolled' && (
                    <button
                      type="button"
                      onClick={() => handleRemovePhoto(photo.id)}
                      aria-label={`Remove ${photo.file.name}`}
                      className="rounded-lg p-1 text-slate-400 hover:bg-slate-100 hover:text-slate-600 focus:outline-none focus:ring-2 focus:ring-indigo-500"
                    >
                      <X className="h-4 w-4" aria-hidden="true" />
                    </button>
                  )}
                </li>
              ))}
            </ul>
          )}
        </div>

        {submitError && (
          <div
            role="alert"
            className="flex items-start gap-2.5 rounded-xl border border-rose-200 bg-rose-50 p-3 text-xs text-rose-700"
          >
            <AlertCircle
              className="mt-0.5 h-4 w-4 shrink-0"
              aria-hidden="true"
            />
            <span>{submitError}</span>
          </div>
        )}

        <div className="flex items-center justify-end gap-2.5 border-t border-slate-100 pt-4">
          <button
            type="button"
            onClick={onClose}
            disabled={isSubmitting}
            className="rounded-xl border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 transition-colors hover:bg-slate-50 focus:outline-none focus:ring-2 focus:ring-indigo-500 disabled:opacity-50"
          >
            {createdProfile ? 'Done' : 'Cancel'}
          </button>
          <button
            type="submit"
            disabled={isSubmitting}
            className="inline-flex items-center gap-2 rounded-xl bg-indigo-600 px-4 py-2 text-sm font-medium text-white shadow-sm transition-colors hover:bg-indigo-700 focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2 disabled:opacity-60"
          >
            {isSubmitting && (
              <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
            )}
            {createdProfile
              ? hasRetryablePhotos
                ? 'Upload Remaining Photos'
                : 'Finish'
              : photos.length > 0
                ? 'Create & Enroll Photos'
                : 'Create Profile'}
          </button>
        </div>
      </form>
    </Modal>
  );
}
