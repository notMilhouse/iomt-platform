import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { EventStreamCallbacks } from './api/events';
import type {
  EmbeddingResponse,
  MeasurementResponse,
  ProfileResponse,
} from './types/api';

const mockListProfiles = vi.fn<() => Promise<ProfileResponse[]>>();
const mockCreateProfile = vi.fn<(payload: { name: string }) => Promise<ProfileResponse>>();
const mockListMeasurements = vi.fn<() => Promise<MeasurementResponse[]>>();
const mockListEmbeddings = vi.fn<() => Promise<EmbeddingResponse[]>>();
const mockEnrollEmbedding = vi.fn<() => Promise<EmbeddingResponse>>();

let latestSseCallbacks: EventStreamCallbacks | null = null;

vi.mock('./api/profiles', () => ({
  listProfiles: (...args: unknown[]) => mockListProfiles(...(args as [])),
  getProfile: vi.fn(),
  createProfile: (...args: unknown[]) =>
    mockCreateProfile(...(args as [{ name: string }])),
  updateProfile: vi.fn(),
  deleteProfile: vi.fn(),
}));

vi.mock('./api/measurements', () => ({
  listMeasurementsByProfile: (...args: unknown[]) =>
    mockListMeasurements(...(args as [])),
  createMeasurement: vi.fn(),
  deleteMeasurement: vi.fn(),
}));

vi.mock('./api/embeddings', () => ({
  listEmbeddings: (...args: unknown[]) => mockListEmbeddings(...(args as [])),
  enrollEmbedding: (...args: unknown[]) => mockEnrollEmbedding(...(args as [])),
  deleteEmbedding: vi.fn(),
}));

vi.mock('./api/events', () => ({
  subscribeToMeasurementEvents: (callbacks: EventStreamCallbacks) => {
    latestSseCallbacks = callbacks;
    callbacks.onStatusChange?.('connected');
    return () => {
      latestSseCallbacks = null;
    };
  },
}));

import { App } from './App';

const sampleProfiles: ProfileResponse[] = [
  {
    id: 'prof-1',
    name: 'Gabriel',
    embeddingCount: 3,
    measurementCount: 2,
    createdAt: '2026-11-20T10:00:00Z',
    updatedAt: '2026-11-28T20:00:00Z',
  },
];

const sampleMeasurements: MeasurementResponse[] = [
  {
    id: 'm-2',
    profileId: 'prof-1',
    weightKg: 78.65,
    sourceDeviceId: 'sim-webcam-01',
    matchDistance: 0.241,
    measuredAt: '2026-11-28T20:15:30Z',
    recordedAt: '2026-11-28T20:15:31Z',
  },
  {
    id: 'm-1',
    profileId: 'prof-1',
    weightKg: 79.15,
    sourceDeviceId: 'manual',
    matchDistance: null,
    measuredAt: '2026-11-25T08:00:00Z',
    recordedAt: '2026-11-25T08:00:05Z',
  },
];

const sampleEmbeddings: EmbeddingResponse[] = [
  {
    id: 'e-1',
    profileId: 'prof-1',
    modelVersion: 'buffalo_s:w600k_mbf:v1',
    detectionConfidence: 0.94,
    createdAt: '2026-11-20T10:05:00Z',
  },
];

describe('App integration', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    window.localStorage.clear();
    latestSseCallbacks = null;
  });

  it('renders profile analytics, persists kg/g unit switch, and handles live SSE weigh-in events', async () => {
    const user = userEvent.setup();
    mockListProfiles.mockResolvedValue(sampleProfiles);
    mockListMeasurements.mockResolvedValue(sampleMeasurements);
    mockListEmbeddings.mockResolvedValue(sampleEmbeddings);

    render(<App />);

    await waitFor(() => {
      expect(screen.getAllByText('78.65 kg').length).toBeGreaterThan(0);
    });

    expect(screen.getByText('Live SSE')).toBeInTheDocument();
    expect(screen.getByText('sim-webcam-01')).toBeInTheDocument();
    expect(screen.getByText('buffalo_s:w600k_mbf:v1')).toBeInTheDocument();

    // Toggle unit switch to grams and check persistence
    const unitToggle = screen.getByRole('switch');
    expect(unitToggle).toHaveAttribute('aria-checked', 'false');
    await user.click(unitToggle);

    expect(unitToggle).toHaveAttribute('aria-checked', 'true');
    expect(screen.getAllByText('78,650 g').length).toBeGreaterThan(0);
    expect(window.localStorage.getItem('smart_scale_weight_unit')).toBe('g');

    // Simulate incoming SSE measurement.recorded event
    act(() => {
      latestSseCallbacks?.onEvent({
        type: 'measurement.recorded',
        measurementId: 'm-3',
        profileId: 'prof-1',
        profileName: 'Gabriel',
        weightKg: 78.4,
        measuredAt: '2026-11-29T08:00:00Z',
      });
    });

    await waitFor(() => {
      expect(screen.getByText(/new weigh-in recorded/i)).toBeInTheDocument();
      expect(
        screen.getByText(/recorded for gabriel: 78,400 g/i),
      ).toBeInTheDocument();
    });
    expect(mockListMeasurements).toHaveBeenCalledTimes(2);
  });

  it('shows an actionable error state with Retry when profiles fail to load', async () => {
    const user = userEvent.setup();
    mockListProfiles
      .mockRejectedValueOnce(new Error('Network unavailable'))
      .mockResolvedValueOnce(sampleProfiles);
    mockListMeasurements.mockResolvedValue(sampleMeasurements);
    mockListEmbeddings.mockResolvedValue(sampleEmbeddings);

    render(<App />);

    await waitFor(() => {
      expect(screen.getByText(/unable to load profiles/i)).toBeInTheDocument();
    });
    expect(screen.getByText(/network unavailable/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /retry connection/i }));

    await waitFor(() => {
      expect(screen.getAllByText('78.65 kg').length).toBeGreaterThan(0);
    });
  });

  it('displays newly enrolled embeddings immediately after creating the first profile with a photo', async () => {
    const user = userEvent.setup();
    const createdProfile: ProfileResponse = {
      id: 'prof-new',
      name: 'Gabriel',
      embeddingCount: 0,
      measurementCount: 0,
      createdAt: '2026-11-28T21:00:00Z',
      updatedAt: '2026-11-28T21:00:00Z',
    };
    const enrolledEmbedding: EmbeddingResponse = {
      id: 'emb-new',
      profileId: 'prof-new',
      modelVersion: 'buffalo_s:w600k_mbf:v1',
      detectionConfidence: 0.91,
      createdAt: '2026-11-28T21:00:02Z',
    };

    mockListProfiles
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce([{ ...createdProfile, embeddingCount: 1 }]);
    mockCreateProfile.mockResolvedValueOnce(createdProfile);
    mockListMeasurements.mockResolvedValue([]);
    mockListEmbeddings
      .mockResolvedValueOnce([])
      .mockResolvedValueOnce([enrolledEmbedding]);
    mockEnrollEmbedding.mockResolvedValueOnce(enrolledEmbedding);

    render(<App />);

    await waitFor(() => {
      expect(
        screen.getByRole('button', { name: /^create profile$/i }),
      ).toBeInTheDocument();
    });

    await user.click(screen.getByRole('button', { name: /^create profile$/i }));
    await user.type(screen.getByLabelText(/profile name/i), 'Gabriel');

    const fileInput = screen.getByLabelText(/reference face photos/i);
    const photo = new File([new Uint8Array([1, 2, 3])], 'portrait.jpg', {
      type: 'image/jpeg',
    });
    await user.upload(fileInput, photo);

    await user.click(
      screen.getByRole('button', { name: /create & enroll photos/i }),
    );

    await waitFor(() => {
      expect(screen.getByText('buffalo_s:w600k_mbf:v1')).toBeInTheDocument();
    });
    expect(screen.getByText(/91%/)).toBeInTheDocument();
  });
});
