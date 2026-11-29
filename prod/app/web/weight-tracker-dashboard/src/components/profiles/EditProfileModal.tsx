import { useEffect, useState, type FormEvent } from 'react';
import { AlertCircle, Loader2 } from 'lucide-react';
import { formatApiErrorMessage } from '../../api/client';
import type { ProfileResponse } from '../../types/api';
import { Modal } from '../common/Modal';

export interface EditProfileModalProps {
  profile: ProfileResponse | null;
  onClose: () => void;
  onUpdateProfile: (profileId: string, name: string) => Promise<ProfileResponse>;
  onSuccess: (updated: ProfileResponse) => void;
}

export function EditProfileModal({
  profile,
  onClose,
  onUpdateProfile,
  onSuccess,
}: EditProfileModalProps) {
  const [name, setName] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [isSubmitting, setIsSubmitting] = useState(false);

  useEffect(() => {
    if (profile) {
      setName(profile.name);
      setError(null);
      setIsSubmitting(false);
    }
  }, [profile]);

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!profile) {
      return;
    }

    const trimmed = name.trim();
    if (!trimmed) {
      setError('Profile name is required.');
      return;
    }
    if (trimmed.length > 100) {
      setError('Profile name must be 100 characters or fewer.');
      return;
    }

    setError(null);
    setIsSubmitting(true);

    try {
      const updated = await onUpdateProfile(profile.id, trimmed);
      onSuccess(updated);
      onClose();
    } catch (err) {
      setError(formatApiErrorMessage(err, 'Failed to update profile.'));
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <Modal
      isOpen={Boolean(profile)}
      onClose={onClose}
      title="Edit Profile"
      description="Update the display name for this profile."
      preventClose={isSubmitting}
    >
      <form onSubmit={handleSubmit} className="space-y-5" noValidate>
        <div>
          <label
            htmlFor="edit-profile-name"
            className="block text-sm font-medium text-slate-700"
          >
            Profile Name <span className="text-rose-500">*</span>
          </label>
          <input
            id="edit-profile-name"
            type="text"
            value={name}
            onChange={(event) => {
              setName(event.target.value);
              if (error) {
                setError(null);
              }
            }}
            maxLength={100}
            required
            disabled={isSubmitting}
            className="mt-1.5 block w-full rounded-xl border border-slate-300 px-3.5 py-2.5 text-sm text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 disabled:bg-slate-100"
          />
        </div>

        {error && (
          <div
            role="alert"
            className="flex items-start gap-2 rounded-xl border border-rose-200 bg-rose-50 p-3 text-xs text-rose-700"
          >
            <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
            <span>{error}</span>
          </div>
        )}

        <div className="flex items-center justify-end gap-2.5 border-t border-slate-100 pt-4">
          <button
            type="button"
            onClick={onClose}
            disabled={isSubmitting}
            className="rounded-xl border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 focus:outline-none focus:ring-2 focus:ring-indigo-500 disabled:opacity-50"
          >
            Cancel
          </button>
          <button
            type="submit"
            disabled={isSubmitting}
            className="inline-flex items-center gap-2 rounded-xl bg-indigo-600 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-indigo-700 focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2 disabled:opacity-60"
          >
            {isSubmitting && (
              <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
            )}
            Save Changes
          </button>
        </div>
      </form>
    </Modal>
  );
}
