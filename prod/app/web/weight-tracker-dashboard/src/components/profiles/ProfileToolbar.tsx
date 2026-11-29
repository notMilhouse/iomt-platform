import {
  Camera,
  Pencil,
  Plus,
  Trash2,
  UserPlus,
  Users,
} from 'lucide-react';
import type { ProfileResponse } from '../../types/api';

export interface ProfileToolbarProps {
  profiles: ProfileResponse[];
  selectedProfile: ProfileResponse | null;
  isLoading: boolean;
  onSelectProfile: (profileId: string) => void;
  onCreateClick: () => void;
  onEditClick: (profile: ProfileResponse) => void;
  onDeleteClick: (profile: ProfileResponse) => void;
  onEnrollFacesClick: (profile: ProfileResponse) => void;
}

export function ProfileToolbar({
  profiles,
  selectedProfile,
  isLoading,
  onSelectProfile,
  onCreateClick,
  onEditClick,
  onDeleteClick,
  onEnrollFacesClick,
}: ProfileToolbarProps) {
  return (
    <section
      aria-label="Profile selection and actions"
      className="rounded-2xl border border-slate-200 bg-white p-4 shadow-sm sm:p-5"
    >
      <div className="flex flex-col gap-4 lg:flex-row lg:items-center lg:justify-between">
        <div className="flex flex-1 flex-col gap-2 sm:flex-row sm:items-center sm:gap-3">
          <label
            htmlFor="profile-selector"
            className="inline-flex items-center gap-2 text-sm font-medium text-slate-700"
          >
            <Users className="h-4 w-4 text-indigo-600" aria-hidden="true" />
            Active Profile
          </label>

          <div className="relative flex-1 sm:max-w-xs">
            <select
              id="profile-selector"
              value={selectedProfile?.id ?? ''}
              onChange={(event) => onSelectProfile(event.target.value)}
              disabled={isLoading || profiles.length === 0}
              className="block w-full rounded-xl border border-slate-300 bg-white px-3.5 py-2.5 text-sm font-medium text-slate-900 shadow-sm transition-colors focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20 disabled:cursor-not-allowed disabled:bg-slate-100 disabled:text-slate-500"
            >
              {profiles.length === 0 ? (
                <option value="">
                  {isLoading ? 'Loading profiles...' : 'No profiles created yet'}
                </option>
              ) : (
                profiles.map((profile) => {
                  const faceLabel =
                    profile.embeddingCount === 1 ? '1 face' : `${profile.embeddingCount} faces`;
                  return (
                    <option key={profile.id} value={profile.id}>
                      {profile.name} ({faceLabel})
                    </option>
                  );
                })
              )}
            </select>
          </div>

          {selectedProfile && (
            <div className="flex flex-wrap items-center gap-2 text-xs text-slate-500">
              <span className="inline-flex items-center gap-1 rounded-full bg-indigo-50 px-2.5 py-1 font-medium text-indigo-700">
                {selectedProfile.embeddingCount}{' '}
                {selectedProfile.embeddingCount === 1 ? 'face' : 'faces'} enrolled
              </span>
              <span className="inline-flex items-center gap-1 rounded-full bg-slate-100 px-2.5 py-1 font-medium text-slate-600">
                {selectedProfile.measurementCount}{' '}
                {selectedProfile.measurementCount === 1 ? 'weigh-in' : 'weigh-ins'}
              </span>
            </div>
          )}
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={onCreateClick}
            className="inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 px-3.5 py-2 text-sm font-medium text-white shadow-sm transition-colors hover:bg-indigo-700 focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2"
          >
            {profiles.length === 0 ? (
              <UserPlus className="h-4 w-4" aria-hidden="true" />
            ) : (
              <Plus className="h-4 w-4" aria-hidden="true" />
            )}
            New Profile
          </button>

          {selectedProfile && (
            <>
              <button
                type="button"
                onClick={() => onEnrollFacesClick(selectedProfile)}
                className="inline-flex items-center gap-1.5 rounded-xl border border-indigo-200 bg-indigo-50 px-3.5 py-2 text-sm font-medium text-indigo-700 transition-colors hover:bg-indigo-100 focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2"
              >
                <Camera className="h-4 w-4" aria-hidden="true" />
                Enroll Faces
              </button>

              <button
                type="button"
                onClick={() => onEditClick(selectedProfile)}
                aria-label={`Edit ${selectedProfile.name}`}
                className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3 py-2 text-sm font-medium text-slate-700 transition-colors hover:bg-slate-50 focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2"
              >
                <Pencil className="h-4 w-4 text-slate-500" aria-hidden="true" />
                <span className="hidden sm:inline">Edit</span>
              </button>

              <button
                type="button"
                onClick={() => onDeleteClick(selectedProfile)}
                aria-label={`Delete ${selectedProfile.name}`}
                className="inline-flex items-center gap-1.5 rounded-xl border border-rose-200 bg-white px-3 py-2 text-sm font-medium text-rose-600 transition-colors hover:bg-rose-50 focus:outline-none focus:ring-2 focus:ring-rose-500 focus:ring-offset-2"
              >
                <Trash2 className="h-4 w-4" aria-hidden="true" />
                <span className="hidden sm:inline">Delete</span>
              </button>
            </>
          )}
        </div>
      </div>
    </section>
  );
}
