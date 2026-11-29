import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { ApiError } from '../../api/client';
import type { EmbeddingResponse, ProfileResponse } from '../../types/api';
import { CreateProfileModal } from './CreateProfileModal';

const createdProfile: ProfileResponse = {
  id: 'profile-123',
  name: 'Gabriel',
  embeddingCount: 0,
  measurementCount: 0,
  createdAt: '2026-11-28T20:00:00Z',
  updatedAt: '2026-11-28T20:00:00Z',
};

const enrolledEmbedding: EmbeddingResponse = {
  id: 'emb-1',
  profileId: 'profile-123',
  modelVersion: 'buffalo_s:w600k_mbf:v1',
  detectionConfidence: 0.96,
  createdAt: '2026-11-28T20:00:05Z',
};

describe('CreateProfileModal', () => {
  it('validates non-empty profile name before submitting', async () => {
    const user = userEvent.setup();
    const onCreateProfile = vi.fn();

    render(
      <CreateProfileModal
        isOpen
        onClose={vi.fn()}
        onCreateProfile={onCreateProfile}
        onEnrollPhoto={vi.fn()}
        onComplete={vi.fn()}
      />,
    );

    await user.click(screen.getByRole('button', { name: /create profile/i }));
    expect(screen.getByText(/profile name is required/i)).toBeInTheDocument();
    expect(onCreateProfile).not.toHaveBeenCalled();
  });

  it('creates profile once, surfaces per-photo 422 errors, and does not duplicate profile on retry', async () => {
    const user = userEvent.setup();
    const onCreateProfile = vi.fn().mockResolvedValue(createdProfile);
    const onEnrollPhoto = vi
      .fn()
      .mockResolvedValueOnce(enrolledEmbedding)
      .mockRejectedValueOnce(
        new ApiError(422, 'No face detected in photo.', {
          status: 422,
          errorCode: 'NO_FACE_DETECTED',
          detail: 'No face detected in photo.',
        }),
      )
      .mockResolvedValueOnce(enrolledEmbedding);
    const onComplete = vi.fn();
    const onClose = vi.fn();

    render(
      <CreateProfileModal
        isOpen
        onClose={onClose}
        onCreateProfile={onCreateProfile}
        onEnrollPhoto={onEnrollPhoto}
        onComplete={onComplete}
      />,
    );

    await user.type(screen.getByLabelText(/profile name/i), '  Gabriel  ');

    const goodFile = new File(['img-1'], 'front.jpg', { type: 'image/jpeg' });
    const badFile = new File(['img-2'], 'blurry.jpg', { type: 'image/jpeg' });
    const fileInput = screen.getByLabelText(/reference face photos/i);
    await user.upload(fileInput, [goodFile, badFile]);

    await user.click(
      screen.getByRole('button', { name: /create & enroll photos/i }),
    );

    await waitFor(() => {
      expect(screen.getByText(/no face detected in photo/i)).toBeInTheDocument();
    });

    expect(onCreateProfile).toHaveBeenCalledTimes(1);
    expect(onCreateProfile).toHaveBeenCalledWith('Gabriel');
    expect(onEnrollPhoto).toHaveBeenCalledTimes(2);
    expect(onClose).not.toHaveBeenCalled();

    // Retry failed photo without re-creating the profile
    await user.click(
      screen.getByRole('button', { name: /upload remaining photos/i }),
    );

    await waitFor(() => {
      expect(onClose).toHaveBeenCalledTimes(1);
    });
    expect(onCreateProfile).toHaveBeenCalledTimes(1);
    expect(onEnrollPhoto).toHaveBeenCalledTimes(3);
  });
});
