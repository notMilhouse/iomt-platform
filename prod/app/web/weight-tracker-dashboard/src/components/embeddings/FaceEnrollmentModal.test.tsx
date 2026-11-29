import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { ApiError } from '../../api/client';
import type { ProfileResponse } from '../../types/api';
import { FaceEnrollmentModal } from './FaceEnrollmentModal';

const sampleProfile: ProfileResponse = {
  id: 'profile-1',
  name: 'Ana',
  embeddingCount: 2,
  measurementCount: 5,
  createdAt: '2026-11-28T18:00:00Z',
  updatedAt: '2026-11-28T18:00:00Z',
};

describe('FaceEnrollmentModal', () => {
  it('validates unsupported MIME types and files larger than 10 MB client-side', () => {
    render(
      <FaceEnrollmentModal
        profile={sampleProfile}
        onClose={vi.fn()}
        onEnrollPhoto={vi.fn()}
        onEnrolled={vi.fn()}
      />,
    );

    const invalidTypeFile = new File(['hello'], 'notes.txt', {
      type: 'text/plain',
    });
    const oversizedFile = new File(['x'], 'huge.jpg', { type: 'image/jpeg' });
    Object.defineProperty(oversizedFile, 'size', { value: 11 * 1024 * 1024 });

    const input = screen.getByLabelText(/choose photos/i);
    fireEvent.change(input, {
      target: { files: [invalidTypeFile, oversizedFile] },
    });

    expect(screen.getByText(/unsupported format/i)).toBeInTheDocument();
    expect(
      screen.getByText(/exceeds the 10 mb maximum size limit/i),
    ).toBeInTheDocument();
  });

  it('displays specific 422 ProblemDetail feedback per uploaded photo', async () => {
    const user = userEvent.setup();
    const onEnrollPhoto = vi.fn().mockRejectedValueOnce(
      new ApiError(422, 'Multiple faces detected.', {
        status: 422,
        errorCode: 'MULTIPLE_FACES_DETECTED',
        detail: 'Multiple faces detected in image.',
      }),
    );

    render(
      <FaceEnrollmentModal
        profile={sampleProfile}
        onClose={vi.fn()}
        onEnrollPhoto={onEnrollPhoto}
        onEnrolled={vi.fn()}
      />,
    );

    const photo = new File(['jpeg-bytes'], 'group.jpg', { type: 'image/jpeg' });
    const input = screen.getByLabelText(/choose photos/i);
    await user.upload(input, photo);

    await user.click(screen.getByRole('button', { name: /enroll 1 photo/i }));

    await waitFor(() => {
      expect(
        screen.getByText(/multiple faces detected in image/i),
      ).toBeInTheDocument();
    });
    expect(onEnrollPhoto).toHaveBeenCalledWith('profile-1', photo, 'group.jpg');
  });
});
