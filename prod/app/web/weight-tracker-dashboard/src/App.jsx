import React, { useState, useEffect, useCallback } from 'react';
import { Plus, User, Trash, XIcon } from 'lucide-react';

const API_BASE_URL = process.env.REACT_APP_API_BASE_URL || 'http://localhost:8080/api';
const MAX_PROFILE_NAME_LENGTH = 100;

function makeRequest(endpoint, options = {}) {
  const { headers: customHeaders = {}, body, ...restOptions } = options;
  const headers = {
    Accept: 'application/json',
    ...customHeaders,
  };

  const isFormData = typeof FormData !== 'undefined' && body instanceof FormData;
  const hasBody = body !== undefined && body !== null;

  if (isFormData) {
    delete headers['Content-Type'];
    delete headers['content-type'];
  } else if (hasBody && !headers['Content-Type'] && !headers['content-type']) {
    headers['Content-Type'] = 'application/json';
  }

  return fetch(endpoint, {
    ...restOptions,
    headers,
    ...(hasBody ? { body } : {}),
  });
}

function validateProfileName(name) {
  const trimmed = (name || '').trim();
  if (!trimmed) {
    return { valid: false, error: 'Please enter a profile name.' };
  }
  if (trimmed.length > MAX_PROFILE_NAME_LENGTH) {
    return {
      valid: false,
      error: `Profile name must be ${MAX_PROFILE_NAME_LENGTH} characters or fewer.`,
    };
  }
  return { valid: true, value: trimmed };
}

function parseTimestamp(value) {
  if (!value) {
    return 0;
  }
  const time = new Date(value).getTime();
  return Number.isNaN(time) ? 0 : time;
}

function formatMeasurementValue(value, useKilograms) {
  const numericValue = Number(value);
  if (!Number.isFinite(numericValue)) {
    return '—';
  }
  return useKilograms
    ? `${numericValue.toFixed(2)} kg`
    : `${Math.round(numericValue * 1000)} g`;
}

function dateFormat(measurementDate) {
  if (!measurementDate) {
    return '—';
  }
  const date = new Date(measurementDate);
  if (Number.isNaN(date.getTime())) {
    return '—';
  }
  return (
    `${date.getDate().toString().padStart(2, '0')}/` +
    `${(date.getMonth() + 1).toString().padStart(2, '0')}/` +
    `${date.getFullYear()} - ` +
    `${date.getHours().toString().padStart(2, '0')}:` +
    `${date.getMinutes().toString().padStart(2, '0')}`
  );
}

function Switch({ enabled, onChange }) {
  return (
    <div className="flex items-center gap-2">
      <p className="text-md text-gray-800">{enabled ? 'kg' : 'g'}</p>
      <button
        type="button"
        role="switch"
        aria-checked={enabled}
        aria-label="Toggle weight unit"
        onClick={() => onChange(!enabled)}
        className={`relative inline-flex h-6 w-11 items-center rounded-full transition ${
          enabled ? 'bg-purple-800' : 'bg-gray-300'
        }`}
      >
        <span
          className={`inline-block h-4 w-4 transform rounded-full bg-white transition ${
            enabled ? 'translate-x-6' : 'translate-x-1'
          }`}
        />
      </button>
    </div>
  );
}

export default function App() {
  const [profiles, setProfiles] = useState([]);
  const [measurements, setMeasurements] = useState([]);
  const [loadingProfiles, setLoadingProfiles] = useState(false);
  const [loadingMeasurements, setLoadingMeasurements] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);

  const [activeModal, setActiveModal] = useState(null);
  const [measurementToDelete, setMeasurementToDelete] = useState(null);
  const [useKilograms, setUseKilograms] = useState(true);

  const [error, setError] = useState(null);
  const [success, setSuccess] = useState(null);

  const [selectedProfile, setSelectedProfile] = useState(null);
  const [profileForm, setProfileForm] = useState({ name: '', images: [] });
  const [editForm, setEditForm] = useState({ name: '' });
  const [addImagesForm, setAddImagesForm] = useState([]);

  const closeModal = useCallback(() => {
    setActiveModal(null);
    setProfileForm({ name: '', images: [] });
    setAddImagesForm([]);
    setMeasurementToDelete(null);
  }, []);

  const fetchProfiles = useCallback(async (signal) => {
    setLoadingProfiles(true);
    try {
      const response = await makeRequest(`${API_BASE_URL}/profiles`, { signal });
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}: ${response.statusText}`);
      }
      const data = await response.json();
      if (signal && signal.aborted) {
        return;
      }
      setProfiles(Array.isArray(data) ? data : []);
    } catch (err) {
      if (err.name === 'AbortError') {
        return;
      }
      console.error('Error fetching profiles:', err);
      setError(`Failed to fetch profiles: ${err.message}`);
    } finally {
      if (!signal || !signal.aborted) {
        setLoadingProfiles(false);
      }
    }
  }, []);

  const fetchMeasurements = useCallback(async (profileId, signal) => {
    setLoadingMeasurements(true);
    try {
      const response = await makeRequest(
        `${API_BASE_URL}/measurements/by-profile/${profileId}`,
        { signal }
      );
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}: ${response.statusText}`);
      }
      const data = await response.json();
      if (signal && signal.aborted) {
        return;
      }
      const sorted = (Array.isArray(data) ? [...data] : []).sort(
        (a, b) => parseTimestamp(b.measuredAt) - parseTimestamp(a.measuredAt)
      );
      setMeasurements(sorted);
    } catch (err) {
      if (err.name === 'AbortError') {
        return;
      }
      console.error('Error fetching measurements:', err);
      setError(`Failed to fetch measurements: ${err.message}`);
      setMeasurements([]);
    } finally {
      if (!signal || !signal.aborted) {
        setLoadingMeasurements(false);
      }
    }
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    fetchProfiles(controller.signal);
    return () => {
      controller.abort();
    };
  }, [fetchProfiles]);

  useEffect(() => {
    if (!selectedProfile) {
      setMeasurements([]);
      return;
    }

    const controller = new AbortController();
    fetchMeasurements(selectedProfile, controller.signal);

    return () => {
      controller.abort();
    };
  }, [selectedProfile, fetchMeasurements]);

  useEffect(() => {
    if (!activeModal) {
      return;
    }

    const handleKeyDown = (event) => {
      if (event.key === 'Escape' && !isSubmitting) {
        closeModal();
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => {
      window.removeEventListener('keydown', handleKeyDown);
    };
  }, [activeModal, isSubmitting, closeModal]);

  const uploadImages = async (profileId, files) => {
    if (!files || files.length === 0) {
      return;
    }

    for (const file of files) {
      const formData = new FormData();
      formData.append('profileId', String(profileId));
      formData.append('image', file);

      const response = await makeRequest(`${API_BASE_URL}/embeddings`, {
        method: 'POST',
        body: formData,
      });

      if (!response.ok) {
        const errorText = await response.text();
        throw new Error(errorText || `HTTP ${response.status} during image upload`);
      }
    }
  };

  const openCreateProfileModal = () => {
    setError(null);
    setProfileForm({ name: '', images: [] });
    setActiveModal('createProfile');
  };

  const openEditProfileModal = () => {
    const profile = profiles.find((p) => String(p.id) === String(selectedProfile));
    setError(null);
    setEditForm({ name: profile ? profile.name : '' });
    setActiveModal('editProfile');
  };

  const openDeleteProfileModal = () => {
    setError(null);
    setActiveModal('deleteProfile');
  };

  const openAddPhotosModal = () => {
    setError(null);
    setAddImagesForm([]);
    setActiveModal('addPhotos');
  };

  const openDeleteMeasurementModal = (measurementId) => {
    setError(null);
    setMeasurementToDelete(measurementId);
    setActiveModal('deleteMeasurement');
  };

  const handleCreateProfile = async (e) => {
    e.preventDefault();

    const validation = validateProfileName(profileForm.name);
    if (!validation.valid) {
      setError(validation.error);
      return;
    }

    const filesToUpload = Array.from(profileForm.images || []);

    setIsSubmitting(true);
    setError(null);
    setSuccess(null);

    try {
      const response = await makeRequest(`${API_BASE_URL}/profiles`, {
        method: 'POST',
        body: JSON.stringify({ name: validation.value }),
      });

      if (!response.ok) {
        const errorText = await response.text();
        throw new Error(errorText || `HTTP ${response.status}`);
      }

      const newProfileData = await response.json();
      closeModal();

      await fetchProfiles();
      setSelectedProfile(String(newProfileData.id));

      if (filesToUpload.length > 0) {
        try {
          await uploadImages(newProfileData.id, filesToUpload);
          setSuccess('Profile created successfully!');
        } catch (uploadErr) {
          console.error('Error uploading images:', uploadErr);
          setError(`Profile created, but failed to upload images: ${uploadErr.message}`);
        }
      } else {
        setSuccess('Profile created successfully!');
      }
    } catch (err) {
      console.error('Error creating profile:', err);
      setError(`Failed to create profile: ${err.message}`);
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleUpdateProfile = async (e) => {
    e.preventDefault();

    if (!selectedProfile) {
      return;
    }

    const validation = validateProfileName(editForm.name);
    if (!validation.valid) {
      setError(validation.error);
      return;
    }

    setIsSubmitting(true);
    setError(null);
    setSuccess(null);

    try {
      const response = await makeRequest(`${API_BASE_URL}/profiles/${selectedProfile}`, {
        method: 'PUT',
        body: JSON.stringify({ name: validation.value }),
      });

      if (!response.ok) {
        const errorText = await response.text();
        throw new Error(errorText || `HTTP ${response.status}`);
      }

      closeModal();
      setSuccess('Profile updated successfully!');
      await fetchProfiles();
    } catch (err) {
      console.error('Error updating profile:', err);
      setError(`Failed to update profile: ${err.message}`);
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleAddNewImage = async (e) => {
    e.preventDefault();

    if (!selectedProfile) {
      return;
    }

    if (!addImagesForm || addImagesForm.length === 0) {
      setError('Please select at least one image.');
      return;
    }

    setIsSubmitting(true);
    setError(null);
    setSuccess(null);

    try {
      await uploadImages(selectedProfile, addImagesForm);
      closeModal();
      setSuccess('Images saved successfully!');
      await fetchProfiles();
    } catch (err) {
      console.error('Error saving images:', err);
      setError(`Failed to save images: ${err.message}`);
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleDeleteMeasurement = async (e) => {
    e.preventDefault();

    if (!measurementToDelete) {
      return;
    }

    setIsSubmitting(true);
    setError(null);
    setSuccess(null);

    try {
      const response = await makeRequest(
        `${API_BASE_URL}/measurements/${measurementToDelete}`,
        { method: 'DELETE' }
      );

      if (!response.ok) {
        const errorText = await response.text();
        throw new Error(errorText || `HTTP ${response.status}: Failed to delete measurement`);
      }

      closeModal();
      setSuccess('Measurement deleted successfully!');
      if (selectedProfile) {
        await fetchMeasurements(selectedProfile);
      }
    } catch (err) {
      console.error('Error deleting measurement:', err);
      setError(`Failed to delete measurement: ${err.message}`);
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleDeleteProfile = async (e) => {
    e.preventDefault();

    if (!selectedProfile) {
      return;
    }

    setIsSubmitting(true);
    setError(null);
    setSuccess(null);

    try {
      const response = await makeRequest(`${API_BASE_URL}/profiles/${selectedProfile}`, {
        method: 'DELETE',
      });

      if (!response.ok) {
        const errorText = await response.text();
        throw new Error(errorText || `HTTP ${response.status}: Failed to delete profile`);
      }

      closeModal();
      setSelectedProfile(null);
      setMeasurements([]);
      setSuccess('Profile deleted successfully!');
      await fetchProfiles();
    } catch (err) {
      console.error('Error deleting profile:', err);
      setError(`Failed to delete profile: ${err.message}`);
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleBackdropClick = (e) => {
    if (e.target === e.currentTarget && !isSubmitting) {
      closeModal();
    }
  };

  return (
    <div className="min-h-screen bg-gray-50 relative">
      <div className="max-w-7xl mx-auto p-6">
        {/* Header */}
        <div className="mb-8">
          <h1 className="text-3xl font-light text-gray-900 mb-2">Smart Scale PoC Dashboard</h1>
        </div>

        {/* Error/Success Messages */}
        {error && (
          <div
            role="alert"
            className="mb-6 bg-red-50 border border-red-200 text-red-800 px-4 py-3 rounded-lg flex items-start justify-between"
          >
            <span className="text-sm">{error}</span>
            <button
              type="button"
              aria-label="Dismiss error"
              onClick={() => setError(null)}
              className="text-red-600 hover:text-red-800 font-bold"
            >
              ×
            </button>
          </div>
        )}
        {success && (
          <div
            role="status"
            className="mb-6 bg-green-50 border border-green-200 text-green-800 px-4 py-3 rounded-lg flex items-start justify-between"
          >
            <span className="text-sm">{success}</span>
            <button
              type="button"
              aria-label="Dismiss success"
              onClick={() => setSuccess(null)}
              className="text-green-600 hover:text-green-800 font-bold"
            >
              ×
            </button>
          </div>
        )}

        {/* Profile Selector */}
        <div className="bg-white rounded-lg shadow-sm p-4 mb-6">
          <div className="flex items-center justify-between mb-2">
            <div className="flex items-center gap-4 flex-1">
              <User className="text-gray-400" size={24} />
              <select
                aria-label="Select profile"
                autoComplete="off"
                value={selectedProfile || ''}
                onChange={(e) => {
                  setError(null);
                  setSelectedProfile(e.target.value ? e.target.value : null);
                }}
                disabled={profiles.length === 0}
                className="flex-1 max-w-xs border-gray-300 h-12 p-4 bg-white border rounded-md text-sm focus:ring-purple-300 focus:border-purple-400"
              >
                {profiles.length === 0 ? (
                  <option value="">No profiles</option>
                ) : (
                  <option value="">Select...</option>
                )}

                {profiles.map((profile) => (
                  <option key={profile.id} value={profile.id}>
                    {profile.name}
                  </option>
                ))}
              </select>
            </div>
            <div className="flex gap-2">
              {selectedProfile && (
                <button
                  type="button"
                  onClick={openDeleteProfileModal}
                  className="px-4 py-2 text-red-600 border border-red-300 rounded-md hover:bg-red-50 text-sm"
                >
                  Delete Profile
                </button>
              )}
              {selectedProfile && (
                <button
                  type="button"
                  onClick={openEditProfileModal}
                  className="px-4 py-2 text-green-600 border border-green-300 rounded-md hover:bg-green-50 text-sm"
                >
                  Edit Profile
                </button>
              )}
              {selectedProfile && (
                <button
                  type="button"
                  onClick={openAddPhotosModal}
                  className="px-4 py-2 text-purple-600 border border-purple-300 rounded-md hover:bg-purple-50 text-sm"
                >
                  Add images
                </button>
              )}

              <button
                type="button"
                onClick={openCreateProfileModal}
                className="flex items-center gap-2 px-4 py-3 bg-gray-900 text-white rounded-md hover:bg-gray-700 text-sm"
              >
                <Plus size={16} />
                New Profile
              </button>
            </div>
          </div>
        </div>

        {/* Modal: New Profile */}
        {activeModal === 'createProfile' && (
          <div
            role="dialog"
            aria-modal="true"
            aria-label="New Profile"
            onClick={handleBackdropClick}
            className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4"
          >
            <form
              noValidate
              onSubmit={handleCreateProfile}
              className="w-full max-w-[600px] border border-gray-100 p-6 rounded-lg bg-white shadow-lg flex flex-col gap-4 items-end"
            >
              <button
                type="button"
                aria-label="Close modal"
                disabled={isSubmitting}
                onClick={closeModal}
                className="text-gray-500 hover:text-gray-700"
              >
                <XIcon size={20} />
              </button>
              <div className="w-full flex flex-col gap-2">
                <label htmlFor="create-profile-name" className="text-gray-900">
                  Full name
                </label>
                <input
                  id="create-profile-name"
                  type="text"
                  placeholder="Insert the full name"
                  value={profileForm.name}
                  onChange={(e) => setProfileForm({ ...profileForm, name: e.target.value })}
                  className="w-full appearance-none outline-none ring-none border border-gray-300 px-4 py-3 rounded-md focus:border-purple-400"
                />
              </div>
              <div className="w-full flex flex-col gap-2">
                <label className="text-gray-900">Add images</label>
                <label className="flex flex-col items-center justify-center w-full h-40 border-2 border-dashed border-gray-300 rounded-lg cursor-pointer hover:bg-gray-50 transition">
                  <div
                    className={
                      profileForm.images.length === 0
                        ? 'text-md text-gray-600'
                        : 'text-md text-green-600'
                    }
                  >
                    {profileForm.images.length === 0
                      ? 'Select images'
                      : `${profileForm.images.length} image(s) selected`}
                  </div>
                  <input
                    aria-label="Profile images"
                    type="file"
                    accept="image/*"
                    onChange={(e) =>
                      setProfileForm({
                        ...profileForm,
                        images: Array.from(e.target.files || []),
                      })
                    }
                    multiple
                    className="hidden"
                  />
                </label>
              </div>
              <div className="flex gap-2">
                <button
                  type="submit"
                  disabled={isSubmitting}
                  className="px-4 py-3 bg-gray-900 text-white rounded-md hover:bg-gray-800 text-sm disabled:opacity-50 disabled:cursor-not-allowed"
                >
                  {isSubmitting ? 'Creating...' : 'Create Profile'}
                </button>
                <button
                  type="button"
                  disabled={isSubmitting}
                  onClick={closeModal}
                  className="px-4 py-3 border border-gray-300 rounded-md hover:bg-gray-50 text-sm"
                >
                  Cancel
                </button>
              </div>
            </form>
          </div>
        )}

        {/* Modal: Edit Profile */}
        {activeModal === 'editProfile' && (
          <div
            role="dialog"
            aria-modal="true"
            aria-label="Edit Profile"
            onClick={handleBackdropClick}
            className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4"
          >
            <form
              noValidate
              onSubmit={handleUpdateProfile}
              className="w-full max-w-[600px] border border-gray-100 p-6 rounded-lg bg-white shadow-lg flex flex-col gap-4 items-end"
            >
              <button
                type="button"
                aria-label="Close modal"
                disabled={isSubmitting}
                onClick={closeModal}
                className="text-gray-500 hover:text-gray-700"
              >
                <XIcon size={20} />
              </button>
              <div className="w-full flex flex-col gap-2">
                <label htmlFor="edit-profile-name" className="text-gray-900">
                  Full name
                </label>
                <input
                  id="edit-profile-name"
                  type="text"
                  placeholder="Insert the full name"
                  value={editForm.name}
                  onChange={(e) => setEditForm({ ...editForm, name: e.target.value })}
                  className="w-full appearance-none outline-none ring-none border border-gray-300 px-4 py-3 rounded-md focus:border-purple-400"
                />
              </div>
              <div className="flex gap-2">
                <button
                  type="submit"
                  disabled={isSubmitting}
                  className="px-4 py-3 bg-gray-900 text-white rounded-md hover:bg-gray-800 text-sm disabled:opacity-50 disabled:cursor-not-allowed"
                >
                  {isSubmitting ? 'Saving...' : 'Save Changes'}
                </button>
                <button
                  type="button"
                  disabled={isSubmitting}
                  onClick={closeModal}
                  className="px-4 py-3 border border-gray-300 rounded-md hover:bg-gray-50 text-sm"
                >
                  Cancel
                </button>
              </div>
            </form>
          </div>
        )}

        {/* Modal: Delete Profile */}
        {activeModal === 'deleteProfile' && (
          <div
            role="dialog"
            aria-modal="true"
            aria-label="Delete Profile"
            onClick={handleBackdropClick}
            className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4"
          >
            <form
              onSubmit={handleDeleteProfile}
              className="w-full max-w-[600px] border border-gray-100 p-6 rounded-lg bg-white shadow-lg flex flex-col gap-4"
            >
              <div className="w-full flex justify-end">
                <button
                  type="button"
                  aria-label="Close modal"
                  disabled={isSubmitting}
                  onClick={closeModal}
                  className="text-gray-500 hover:text-gray-700"
                >
                  <XIcon size={20} />
                </button>
              </div>
              <h2 className="text-xl">Are you sure you want to delete this profile?</h2>
              <div className="gap-2 grid grid-cols-2">
                <button
                  type="submit"
                  disabled={isSubmitting}
                  className="px-4 py-3 w-full bg-red-700 text-white rounded-md hover:bg-red-800 text-sm disabled:opacity-50 disabled:cursor-not-allowed"
                >
                  {isSubmitting ? 'Deleting...' : 'Delete'}
                </button>
                <button
                  type="button"
                  disabled={isSubmitting}
                  onClick={closeModal}
                  className="px-4 py-3 w-full border border-gray-300 rounded-md hover:bg-gray-50 text-sm"
                >
                  Cancel
                </button>
              </div>
            </form>
          </div>
        )}

        {/* Modal: Add Photos */}
        {activeModal === 'addPhotos' && (
          <div
            role="dialog"
            aria-modal="true"
            aria-label="Add Photos"
            onClick={handleBackdropClick}
            className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4"
          >
            <form
              noValidate
              onSubmit={handleAddNewImage}
              className="w-full max-w-[600px] border border-gray-100 p-6 rounded-lg bg-white shadow-lg flex flex-col gap-4"
            >
              <div className="w-full flex justify-end">
                <button
                  type="button"
                  aria-label="Close modal"
                  disabled={isSubmitting}
                  onClick={closeModal}
                  className="text-gray-500 hover:text-gray-700"
                >
                  <XIcon size={20} />
                </button>
              </div>
              <div className="w-full flex flex-col gap-2">
                <label className="text-gray-900">Add images</label>
                <label className="flex flex-col items-center justify-center w-full h-40 border-2 border-dashed border-gray-300 rounded-lg cursor-pointer hover:bg-gray-50 transition">
                  <div
                    className={
                      addImagesForm.length === 0
                        ? 'text-md text-gray-600'
                        : 'text-md text-green-600'
                    }
                  >
                    {addImagesForm.length === 0
                      ? 'Select images'
                      : `${addImagesForm.length} image(s) selected`}
                  </div>
                  <input
                    aria-label="Additional profile images"
                    type="file"
                    accept="image/*"
                    onChange={(e) => setAddImagesForm(Array.from(e.target.files || []))}
                    multiple
                    className="hidden"
                  />
                </label>
              </div>
              <div className="gap-2 grid grid-cols-2">
                <button
                  type="submit"
                  disabled={isSubmitting}
                  className="px-4 py-3 bg-gray-900 text-white rounded-md hover:bg-gray-800 text-sm disabled:opacity-50 disabled:cursor-not-allowed"
                >
                  {isSubmitting ? 'Uploading...' : 'Add Photos'}
                </button>
                <button
                  type="button"
                  disabled={isSubmitting}
                  onClick={closeModal}
                  className="px-4 py-3 w-full border border-gray-300 rounded-md hover:bg-gray-50 text-sm"
                >
                  Cancel
                </button>
              </div>
            </form>
          </div>
        )}

        {/* Modal: Delete Measurement */}
        {activeModal === 'deleteMeasurement' && (
          <div
            role="dialog"
            aria-modal="true"
            aria-label="Delete Measurement"
            onClick={handleBackdropClick}
            className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4"
          >
            <form
              onSubmit={handleDeleteMeasurement}
              className="w-full max-w-[600px] border border-gray-100 p-6 rounded-lg bg-white shadow-lg flex flex-col gap-4"
            >
              <div className="w-full flex justify-end">
                <button
                  type="button"
                  aria-label="Close modal"
                  disabled={isSubmitting}
                  onClick={closeModal}
                  className="text-gray-500 hover:text-gray-700"
                >
                  <XIcon size={20} />
                </button>
              </div>
              <h2 className="text-xl">Are you sure you want to delete this measurement?</h2>
              <div className="gap-2 grid grid-cols-2">
                <button
                  type="submit"
                  disabled={isSubmitting}
                  className="px-4 py-3 w-full bg-red-700 text-white rounded-md hover:bg-red-800 text-sm disabled:opacity-50 disabled:cursor-not-allowed"
                >
                  {isSubmitting ? 'Deleting...' : 'Delete'}
                </button>
                <button
                  type="button"
                  disabled={isSubmitting}
                  onClick={closeModal}
                  className="px-4 py-3 w-full border border-gray-300 rounded-md hover:bg-gray-50 text-sm"
                >
                  Cancel
                </button>
              </div>
            </form>
          </div>
        )}

        {/* Measurements Table */}
        {selectedProfile && (
          <div className="bg-white rounded-lg shadow-sm p-6">
            <div className="flex items-center justify-between mb-4">
              <h2 className="text-xl text-gray-900">Measurements</h2>
              <Switch enabled={useKilograms} onChange={setUseKilograms} />
            </div>

            {loadingMeasurements ? (
              <div className="text-center py-8 text-gray-500">Loading...</div>
            ) : measurements.length === 0 ? (
              <div className="text-center py-8 text-gray-500">No measurements yet.</div>
            ) : (
              <div className="space-y-2">
                <div className="grid grid-cols-3 gap-2 w-full">
                  <p className="text-lg text-gray-800 pl-4">Date</p>
                  <p className="text-lg text-gray-800 text-center">Measurement</p>
                  <p className="text-lg text-gray-800 text-right pr-20">Delete</p>
                </div>
                {measurements.map((measurement) => (
                  <div
                    key={measurement.id}
                    className="flex items-center justify-between py-3 px-4 border border-gray-300 hover:bg-gray-50 rounded-md"
                  >
                    <div className="grid grid-cols-3 gap-2 w-full">
                      <p className="text-lg text-gray-600">
                        {dateFormat(measurement.measuredAt)}
                      </p>
                      <p className="text-lg text-gray-600 text-center">
                        {formatMeasurementValue(measurement.value, useKilograms)}
                      </p>
                      <div className="w-full flex justify-end pr-20">
                        <button
                          type="button"
                          aria-label="Delete measurement"
                          onClick={() => openDeleteMeasurementModal(measurement.id)}
                          className="text-red-500 hover:text-red-700 text-sm"
                        >
                          <Trash size={20} />
                        </button>
                      </div>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>
        )}

        {/* Empty State */}
        {!selectedProfile && !loadingProfiles && profiles.length === 0 && (
          <div className="bg-white rounded-lg shadow-sm p-12 text-center">
            <User className="mx-auto text-gray-300 mb-4" size={48} />
            <p className="text-gray-500 mb-4">
              No profiles yet. Create your first profile to get started!
            </p>
            <button
              type="button"
              onClick={openCreateProfileModal}
              className="px-6 py-3 bg-gray-900 text-white rounded-md hover:bg-gray-800"
            >
              Create Profile
            </button>
          </div>
        )}
      </div>
    </div>
  );
}
