import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { EventStreamCallbacks } from './api/events';
import type {
  AuthResponse,
  CreateHealthMetricRequest,
  DeviceModuleResponse,
  EmbeddingResponse,
  HealthMetricResponse,
  LoginRequest,
  MeasurementResponse,
  ProfileResponse,
  RegisterRequest,
  UnassignedMeasurementResponse,
  UpdateDeviceRequest,
} from './types/api';

const mockLogin = vi.fn<(payload: LoginRequest) => Promise<AuthResponse>>();
const mockRegister = vi.fn<(payload: RegisterRequest) => Promise<AuthResponse>>();
const mockRefreshSession = vi.fn<() => Promise<AuthResponse>>();
const mockLogout = vi.fn<() => Promise<void>>();

const mockListProfiles = vi.fn<() => Promise<ProfileResponse[]>>();
const mockCreateProfile =
  vi.fn<(payload: { name: string }) => Promise<ProfileResponse>>();
const mockListMeasurements = vi.fn<() => Promise<MeasurementResponse[]>>();
const mockListEmbeddings = vi.fn<() => Promise<EmbeddingResponse[]>>();
const mockEnrollEmbedding = vi.fn<() => Promise<EmbeddingResponse>>();

const mockListDevices = vi.fn<() => Promise<DeviceModuleResponse[]>>();
const mockUpdateDevice =
  vi.fn<
    (
      deviceId: string,
      payload: UpdateDeviceRequest,
    ) => Promise<DeviceModuleResponse>
  >();

const mockListUnassigned =
  vi.fn<() => Promise<UnassignedMeasurementResponse[]>>();
const mockClaimUnassigned =
  vi.fn<
    (id: string, payload: { profileId: string }) => Promise<MeasurementResponse>
  >();
const mockDiscardUnassigned = vi.fn<(id: string) => Promise<void>>();

const mockListHealthMetrics =
  vi.fn<
    (params?: {
      profileId?: string;
      metricType?: string;
    }) => Promise<HealthMetricResponse[]>
  >();
const mockCreateHealthMetric =
  vi.fn<
    (payload: CreateHealthMetricRequest) => Promise<HealthMetricResponse>
  >();
const mockDeleteHealthMetric = vi.fn<(metricId: string) => Promise<void>>();

let latestSseCallbacks: EventStreamCallbacks | null = null;

vi.mock('./api/auth', () => ({
  login: (...args: unknown[]) => mockLogin(...(args as [LoginRequest])),
  register: (...args: unknown[]) => mockRegister(...(args as [RegisterRequest])),
  refreshSession: (...args: unknown[]) => mockRefreshSession(...(args as [])),
  logout: (...args: unknown[]) => mockLogout(...(args as [])),
  getMe: vi.fn(),
  createSseTicket: vi.fn().mockResolvedValue({
    ticket: 'sse-ticket-1',
    expiresInSeconds: 30,
  }),
}));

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

vi.mock('./api/devices', () => ({
  listDevices: (...args: unknown[]) => mockListDevices(...(args as [])),
  getDevice: vi.fn(),
  updateDevice: (...args: unknown[]) =>
    mockUpdateDevice(...(args as [string, UpdateDeviceRequest])),
}));

vi.mock('./api/unassigned', () => ({
  listUnassignedMeasurements: (...args: unknown[]) =>
    mockListUnassigned(...(args as [])),
  claimUnassignedMeasurement: (...args: unknown[]) =>
    mockClaimUnassigned(...(args as [string, { profileId: string }])),
  discardUnassignedMeasurement: (...args: unknown[]) =>
    mockDiscardUnassigned(...(args as [string])),
}));

vi.mock('./api/metrics', () => ({
  listHealthMetrics: (...args: unknown[]) =>
    mockListHealthMetrics(
      ...(args as [{ profileId?: string; metricType?: string }]),
    ),
  createHealthMetric: (...args: unknown[]) =>
    mockCreateHealthMetric(...(args as [CreateHealthMetricRequest])),
  deleteHealthMetric: (...args: unknown[]) =>
    mockDeleteHealthMetric(...(args as [string])),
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
import { AuthProvider } from './context/AuthContext';

const sampleAuthResponse: AuthResponse = {
  accessToken: 'jwt-access-token',
  expiresInSeconds: 900,
  user: {
    id: 'user-1',
    email: 'admin@household.local',
    role: 'ADMIN',
    householdId: 'hh-1',
    householdName: 'Main Household',
  },
};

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

const sampleDevices: DeviceModuleResponse[] = [
  {
    id: 'dev-row-1',
    clusterId: 'cluster-1',
    clusterSlug: 'home-main',
    clusterName: 'Home Main Station',
    deviceId: 'esp32s3-scale-01',
    displayName: 'Bathroom Smart Scale',
    deviceType: 'esp32s3',
    capabilities: { identity: 'face_embedding', sensor: 'hx711_scale' },
    firmwareVersion: '2.1.0',
    status: 'online',
    lastSeenAt: '2026-11-28T20:15:00Z',
    createdAt: '2026-11-01T08:00:00Z',
  },
  {
    id: 'dev-row-2',
    clusterId: 'cluster-1',
    clusterSlug: 'home-main',
    clusterName: 'Home Main Station',
    deviceId: 'sim-webcam-01',
    displayName: 'Lab Webcam Simulator',
    deviceType: 'simulator',
    capabilities: { identity: 'face_embedding' },
    firmwareVersion: '1.0.0-sim',
    status: 'offline',
    lastSeenAt: '2026-11-27T18:00:00Z',
    createdAt: '2026-11-01T09:00:00Z',
  },
];

const sampleUnassigned: UnassignedMeasurementResponse[] = [
  {
    id: 'un-1',
    deviceId: 'esp32s3-scale-01',
    weightKg: 78.9,
    bestDistance: 0.512,
    candidateProfileId: 'prof-1',
    candidateProfileName: 'Gabriel',
    measuredAt: '2026-11-28T21:10:00Z',
    recordedAt: '2026-11-28T21:10:02Z',
    expiresAt: '2026-12-05T21:10:02Z',
  },
];

const sampleBmiMetrics: HealthMetricResponse[] = [
  {
    id: 'hm-1',
    profileId: 'prof-1',
    clusterId: 'cluster-1',
    sourceDeviceId: 'manual',
    metricType: 'BMI',
    value: 23.4,
    unit: 'kg/m²',
    matchModality: null,
    matchConfidence: null,
    metadata: {},
    measuredAt: '2026-11-28T10:00:00Z',
    recordedAt: '2026-11-28T10:00:05Z',
  },
];

function renderApp() {
  return render(
    <AuthProvider>
      <App />
    </AuthProvider>,
  );
}

describe('App integration', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    window.localStorage.clear();
    latestSseCallbacks = null;
    mockRefreshSession.mockResolvedValue(sampleAuthResponse);
    mockLogout.mockResolvedValue(undefined);
    mockListDevices.mockResolvedValue([]);
    mockListUnassigned.mockResolvedValue([]);
    mockListHealthMetrics.mockResolvedValue([]);
  });

  it('shows Login/Register view when unauthenticated and lets a user sign in to reach the dashboard', async () => {
    const user = userEvent.setup();
    mockRefreshSession.mockRejectedValueOnce(new Error('No active session'));
    mockLogin.mockResolvedValueOnce(sampleAuthResponse);
    mockListProfiles.mockResolvedValue(sampleProfiles);
    mockListMeasurements.mockResolvedValue(sampleMeasurements);
    mockListEmbeddings.mockResolvedValue(sampleEmbeddings);

    renderApp();

    await waitFor(() => {
      expect(
        screen.getByRole('tab', { name: /sign in/i }),
      ).toBeInTheDocument();
    });
    expect(
      screen.getByRole('tab', { name: /create account/i }),
    ).toBeInTheDocument();
    expect(latestSseCallbacks).toBeNull();

    // Switch to Create Account tab and verify optional household field renders
    await user.click(screen.getByRole('tab', { name: /create account/i }));
    expect(screen.getByLabelText(/household name/i)).toBeInTheDocument();

    // Switch back to Sign In and authenticate
    await user.click(screen.getByRole('tab', { name: /sign in/i }));
    await user.type(
      screen.getByLabelText(/email address/i),
      'admin@household.local',
    );
    await user.type(screen.getByLabelText(/password/i), 'supersecret123');
    await user.click(screen.getByRole('button', { name: /^sign in$/i }));

    await waitFor(() => {
      expect(screen.getAllByText('78.65 kg').length).toBeGreaterThan(0);
    });
    expect(mockLogin).toHaveBeenCalledWith({
      email: 'admin@household.local',
      password: 'supersecret123',
    });
    expect(screen.getByText('admin@household.local')).toBeInTheDocument();
    expect(screen.getByText('ADMIN')).toBeInTheDocument();
    expect(screen.getByText('Main Household')).toBeInTheDocument();

    // Sign out returns to Login view
    await user.click(screen.getByRole('button', { name: /sign out/i }));
    await waitFor(() => {
      expect(
        screen.getByRole('button', { name: /^sign in$/i }),
      ).toBeInTheDocument();
    });
  });

  it('renders profile analytics, persists kg/g unit switch, and handles live SSE weigh-in events', async () => {
    const user = userEvent.setup();
    mockListProfiles.mockResolvedValue(sampleProfiles);
    mockListMeasurements.mockResolvedValue(sampleMeasurements);
    mockListEmbeddings.mockResolvedValue(sampleEmbeddings);

    renderApp();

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

  it('renders Unassigned Queue tab, claims a pending reading to a profile, and refreshes on SSE unassigned events', async () => {
    const user = userEvent.setup();
    mockListProfiles.mockResolvedValue(sampleProfiles);
    mockListMeasurements.mockResolvedValue(sampleMeasurements);
    mockListEmbeddings.mockResolvedValue(sampleEmbeddings);
    mockListUnassigned.mockResolvedValue(sampleUnassigned);
    mockClaimUnassigned.mockResolvedValueOnce({
      id: 'm-claimed',
      profileId: 'prof-1',
      weightKg: 78.9,
      sourceDeviceId: 'esp32s3-scale-01',
      matchDistance: 0.512,
      measuredAt: '2026-11-28T21:10:00Z',
      recordedAt: '2026-11-28T21:10:05Z',
    });

    renderApp();

    await waitFor(() => {
      expect(
        screen.getByLabelText('1 unassigned readings'),
      ).toBeInTheDocument();
    });

    await user.click(screen.getByRole('tab', { name: /unassigned/i }));

    await waitFor(() => {
      expect(screen.getByText('78.90 kg')).toBeInTheDocument();
    });
    expect(screen.getByText('esp32s3-scale-01')).toBeInTheDocument();
    expect(screen.getByText(/best distance: 0\.512/i)).toBeInTheDocument();

    await user.click(
      screen.getByRole('button', { name: /claim to profile/i }),
    );

    await waitFor(() => {
      expect(mockClaimUnassigned).toHaveBeenCalledWith('un-1', {
        profileId: 'prof-1',
      });
      expect(screen.getByText(/no unassigned readings/i)).toBeInTheDocument();
    });

    // Simulate incoming SSE measurement.unassigned event triggering a refresh
    act(() => {
      latestSseCallbacks?.onEvent({
        type: 'measurement.unassigned',
        unassignedId: 'un-2',
        deviceId: 'esp32s3-scale-01',
        weightKg: 80.2,
      });
    });

    await waitFor(() => {
      expect(mockListUnassigned).toHaveBeenCalledTimes(2);
      expect(
        screen.getByText(/unassigned reading queued/i),
      ).toBeInTheDocument();
    });
  });

  it('renders Devices tab with online/offline modules, cluster metadata, and ADMIN inline rename', async () => {
    const user = userEvent.setup();
    mockListProfiles.mockResolvedValue(sampleProfiles);
    mockListMeasurements.mockResolvedValue(sampleMeasurements);
    mockListEmbeddings.mockResolvedValue(sampleEmbeddings);
    mockListDevices.mockResolvedValue(sampleDevices);
    mockUpdateDevice.mockResolvedValueOnce({
      ...sampleDevices[0],
      displayName: 'Master Bath Scale',
    });

    renderApp();

    await waitFor(() => {
      expect(screen.getByRole('tab', { name: /devices/i })).toBeInTheDocument();
    });

    await user.click(screen.getByRole('tab', { name: /devices/i }));

    await waitFor(() => {
      expect(screen.getByText('Home Main Station')).toBeInTheDocument();
    });
    expect(screen.getByText('home-main')).toBeInTheDocument();
    expect(screen.getByText('Bathroom Smart Scale')).toBeInTheDocument();
    expect(screen.getByText('Lab Webcam Simulator')).toBeInTheDocument();
    expect(screen.getByText('online')).toBeInTheDocument();
    expect(screen.getByText('offline')).toBeInTheDocument();
    expect(screen.getByText('2.1.0')).toBeInTheDocument();
    expect(screen.getByText('esp32s3')).toBeInTheDocument();

    // Admin inline rename
    await user.click(
      screen.getByRole('button', { name: /rename bathroom smart scale/i }),
    );
    const renameInput = screen.getByLabelText(/rename esp32s3-scale-01/i);
    await user.clear(renameInput);
    await user.type(renameInput, 'Master Bath Scale');
    await user.click(
      screen.getByRole('button', { name: /save device name/i }),
    );

    await waitFor(() => {
      expect(mockUpdateDevice).toHaveBeenCalledWith('esp32s3-scale-01', {
        displayName: 'Master Bath Scale',
      });
      expect(screen.getByText('Master Bath Scale')).toBeInTheDocument();
    });
  });

  it('hides device rename controls for MEMBER users and supports discarding unassigned readings', async () => {
    const user = userEvent.setup();
    mockRefreshSession.mockResolvedValueOnce({
      ...sampleAuthResponse,
      user: {
        ...sampleAuthResponse.user,
        email: 'member@household.local',
        role: 'MEMBER',
      },
    });
    mockListProfiles.mockResolvedValue(sampleProfiles);
    mockListMeasurements.mockResolvedValue(sampleMeasurements);
    mockListEmbeddings.mockResolvedValue(sampleEmbeddings);
    mockListDevices.mockResolvedValue(sampleDevices);
    mockListUnassigned.mockResolvedValue(sampleUnassigned);
    mockDiscardUnassigned.mockResolvedValueOnce(undefined);

    renderApp();

    await waitFor(() => {
      expect(screen.getByText('MEMBER')).toBeInTheDocument();
    });

    await user.click(screen.getByRole('tab', { name: /devices/i }));
    await waitFor(() => {
      expect(screen.getByText('Bathroom Smart Scale')).toBeInTheDocument();
    });
    expect(
      screen.queryByRole('button', { name: /rename bathroom smart scale/i }),
    ).not.toBeInTheDocument();

    await user.click(screen.getByRole('tab', { name: /unassigned/i }));
    await waitFor(() => {
      expect(screen.getByText('78.90 kg')).toBeInTheDocument();
    });
    await user.click(screen.getByRole('button', { name: /discard/i }));
    await waitFor(() => {
      expect(mockDiscardUnassigned).toHaveBeenCalledWith('un-1');
      expect(screen.getByText(/no unassigned readings/i)).toBeInTheDocument();
    });
  });

  it('switches IoMT health metric type and records a new metric reading', async () => {
    const user = userEvent.setup();
    mockListProfiles.mockResolvedValue(sampleProfiles);
    mockListMeasurements.mockResolvedValue(sampleMeasurements);
    mockListEmbeddings.mockResolvedValue(sampleEmbeddings);
    mockListHealthMetrics.mockImplementation(async (params) => {
      if (params?.metricType === 'BMI') {
        return sampleBmiMetrics;
      }
      return [];
    });
    mockCreateHealthMetric.mockResolvedValueOnce({
      id: 'hm-new',
      profileId: 'prof-1',
      clusterId: null,
      sourceDeviceId: 'manual',
      metricType: 'BP_SYS_MMHG',
      value: 118,
      unit: 'mmHg',
      matchModality: null,
      matchConfidence: null,
      metadata: {},
      measuredAt: '2026-11-29T08:00:00.000Z',
      recordedAt: '2026-11-29T08:00:01.000Z',
    });

    renderApp();

    await waitFor(() => {
      expect(screen.getByText('Health Metrics (IoMT)')).toBeInTheDocument();
      expect(screen.getByText('23.4 kg/m²')).toBeInTheDocument();
    });

    // Switch metric type to Systolic BP
    await user.click(screen.getByRole('button', { name: /systolic bp/i }));

    await waitFor(() => {
      expect(mockListHealthMetrics).toHaveBeenCalledWith(
        { profileId: 'prof-1', metricType: 'BP_SYS_MMHG' },
        expect.any(AbortSignal),
      );
    });

    // Open log form and submit a reading
    await user.click(screen.getByRole('button', { name: /log systolic bp/i }));
    await user.type(screen.getByLabelText(/systolic bp \(mmhg\)/i), '118');
    await user.click(screen.getByRole('button', { name: /save metric/i }));

    await waitFor(() => {
      expect(mockCreateHealthMetric).toHaveBeenCalledWith(
        expect.objectContaining({
          profileId: 'prof-1',
          metricType: 'BP_SYS_MMHG',
          value: 118,
          unit: 'mmHg',
        }),
      );
      expect(screen.getByText('118 mmHg')).toBeInTheDocument();
    });
  });

  it('shows an actionable error state with Retry when profiles fail to load', async () => {
    const user = userEvent.setup();
    mockListProfiles
      .mockRejectedValueOnce(new Error('Network unavailable'))
      .mockResolvedValueOnce(sampleProfiles);
    mockListMeasurements.mockResolvedValue(sampleMeasurements);
    mockListEmbeddings.mockResolvedValue(sampleEmbeddings);

    renderApp();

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

    renderApp();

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
