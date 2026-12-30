import { useCallback, useState } from 'react';
import {
  AlertCircle,
  Cpu,
  Inbox,
  LayoutDashboard,
  LogOut,
  Radio,
  RefreshCw,
  Scale,
  UserPlus,
} from 'lucide-react';
import { formatApiErrorMessage } from './api/client';
import { LoginView } from './components/auth/LoginView';
import { ToastContainer } from './components/common/ToastContainer';
import { UnitSwitch } from './components/common/UnitSwitch';
import { DevicesView } from './components/devices/DevicesView';
import { EmbeddingsPanel } from './components/embeddings/EmbeddingsPanel';
import { FaceEnrollmentModal } from './components/embeddings/FaceEnrollmentModal';
import { DeleteMeasurementModal } from './components/measurements/DeleteMeasurementModal';
import { KpiSummaryCards } from './components/measurements/KpiSummaryCards';
import { ManualMeasurementModal } from './components/measurements/ManualMeasurementModal';
import { MeasurementsTable } from './components/measurements/MeasurementsTable';
import { UnassignedQueueView } from './components/measurements/UnassignedQueueView';
import { WeightTrendChart } from './components/measurements/WeightTrendChart';
import {
  HealthMetricsSection,
  type HealthMetricType,
} from './components/metrics/HealthMetricsSection';
import { CreateProfileModal } from './components/profiles/CreateProfileModal';
import { DeleteProfileModal } from './components/profiles/DeleteProfileModal';
import { EditProfileModal } from './components/profiles/EditProfileModal';
import { ProfileToolbar } from './components/profiles/ProfileToolbar';
import { useAuth } from './context/AuthContext';
import { useClusterTree } from './hooks/useClusterTree';
import { useDevices } from './hooks/useDevices';
import { useEmbeddings } from './hooks/useEmbeddings';
import { useLiveMeasurements } from './hooks/useLiveMeasurements';
import { useMeasurements } from './hooks/useMeasurements';
import { useMetrics } from './hooks/useMetrics';
import { useProfiles } from './hooks/useProfiles';
import { useToast } from './hooks/useToast';
import { useUnassigned } from './hooks/useUnassigned';
import type {
  AuthUser,
  CreateHealthMetricRequest,
  LiveConnectionState,
  MeasurementResponse,
  ProfileResponse,
  SseMeasurementEvent,
  WeightUnit,
} from './types/api';
import { formatWeight, loadSavedUnit, saveUnit } from './utils/units';

type DashboardTab = 'overview' | 'unassigned' | 'devices';

type ActiveModal =
  | null
  | { type: 'createProfile' }
  | { type: 'editProfile'; profile: ProfileResponse }
  | { type: 'deleteProfile'; profile: ProfileResponse }
  | { type: 'enrollFace'; profile: ProfileResponse }
  | { type: 'manualMeasurement'; profile: ProfileResponse }
  | { type: 'deleteMeasurement'; measurement: MeasurementResponse };

const LIVE_PILL_STYLES: Record<
  LiveConnectionState,
  { container: string; dot: string; label: string }
> = {
  connected: {
    container: 'border-emerald-200 bg-emerald-50 text-emerald-700',
    dot: 'bg-emerald-500',
    label: 'Live SSE',
  },
  connecting: {
    container: 'border-amber-200 bg-amber-50 text-amber-700',
    dot: 'bg-amber-500 animate-pulse',
    label: 'Connecting...',
  },
  disconnected: {
    container: 'border-slate-200 bg-slate-100 text-slate-600',
    dot: 'bg-slate-400',
    label: 'Reconnecting...',
  },
};

interface AuthenticatedDashboardProps {
  user: AuthUser;
  onLogout: () => Promise<void>;
}

function AuthenticatedDashboard({
  user,
  onLogout,
}: AuthenticatedDashboardProps) {
  const [activeTab, setActiveTab] = useState<DashboardTab>('overview');
  const [unit, setUnit] = useState<WeightUnit>(() => loadSavedUnit());
  const [activeModal, setActiveModal] = useState<ActiveModal>(null);
  const [selectedMetricType, setSelectedMetricType] =
    useState<HealthMetricType>('BMI');
  const [isLoggingOut, setIsLoggingOut] = useState(false);

  const { toasts, addToast, dismissToast } = useToast();
  const {
    profiles,
    selectedProfileId,
    selectedProfile,
    setSelectedProfileId,
    isLoadingProfiles,
    profilesError,
    refreshProfiles,
    createProfile,
    updateProfile,
    deleteProfile,
  } = useProfiles();

  const {
    measurements,
    isLoadingMeasurements,
    measurementsError,
    refreshMeasurements,
    addManualMeasurement,
    deleteMeasurement,
  } = useMeasurements(selectedProfileId);

  const {
    embeddings,
    isLoadingEmbeddings,
    embeddingsError,
    refreshEmbeddings,
    enrollPhoto,
    deleteEmbedding,
  } = useEmbeddings(selectedProfileId);

  const {
    metrics,
    isLoadingMetrics,
    metricsError,
    refreshMetrics,
    recordMetric,
    deleteMetric,
  } = useMetrics(selectedProfileId, selectedMetricType);

  const {
    unassigned,
    isLoadingUnassigned,
    unassignedError,
    refreshUnassigned,
    claimMeasurement,
    discardMeasurement,
  } = useUnassigned(true);

  const {
    devices,
    isLoadingDevices,
    devicesError,
    refreshDevices,
    updateDevice,
  } = useDevices(true);

  const {
    tree: topologyTree,
    isLoadingTree,
    treeError,
    refreshTree,
  } = useClusterTree(activeTab === 'devices');

  const handleUnitChange = useCallback((nextUnit: WeightUnit) => {
    setUnit(nextUnit);
    saveUnit(nextUnit);
  }, []);

  const handleLiveEvent = useCallback(
    (event: SseMeasurementEvent) => {
      if (event.type === 'measurement.recorded') {
        const who = event.profileName || 'a profile';
        const weightText =
          typeof event.weightKg === 'number'
            ? `: ${formatWeight(event.weightKg, unit)}`
            : '';

        addToast({
          variant: 'success',
          title: 'New weigh-in recorded',
          message: `Recorded for ${who}${weightText}`,
        });

        void refreshProfiles({ silent: true });
        if (event.profileId && event.profileId === selectedProfileId) {
          void refreshMeasurements({ silent: true });
        }
      } else if (event.type === 'measurement.failed') {
        addToast({
          variant: 'warning',
          title: 'Weigh-in identification failed',
          message:
            event.reason === 'NO_PROFILE_MATCH'
              ? 'No enrolled face matched within the recognition threshold.'
              : event.reason ||
                'Unable to match incoming weigh-in to a profile.',
        });
      } else if (event.type === 'measurement.unassigned') {
        const weightText =
          typeof event.weightKg === 'number'
            ? ` (${formatWeight(event.weightKg, unit)})`
            : '';
        addToast({
          variant: 'warning',
          title: 'Unassigned reading queued',
          message: `An unmatched reading${weightText} is awaiting review in the Unassigned queue.`,
        });
        void refreshUnassigned({ silent: true });
      } else if (event.type === 'device.status') {
        void refreshDevices({ silent: true });
      }
    },
    [
      addToast,
      refreshDevices,
      refreshMeasurements,
      refreshProfiles,
      refreshUnassigned,
      selectedProfileId,
      unit,
    ],
  );

  const { connectionState } = useLiveMeasurements(handleLiveEvent, true);
  const liveStyle = LIVE_PILL_STYLES[connectionState];

  const handleSignOut = useCallback(async () => {
    setIsLoggingOut(true);
    try {
      await onLogout();
    } finally {
      setIsLoggingOut(false);
    }
  }, [onLogout]);

  const handleDeleteEmbedding = useCallback(
    async (embeddingId: string) => {
      try {
        await deleteEmbedding(embeddingId);
        addToast({
          variant: 'info',
          title: 'Face embedding removed',
          message: 'The selected reference vector has been deleted.',
        });
        void refreshProfiles({ silent: true });
      } catch (err) {
        addToast({
          variant: 'error',
          title: 'Failed to delete embedding',
          message: formatApiErrorMessage(err),
        });
      }
    },
    [addToast, deleteEmbedding, refreshProfiles],
  );

  const handleClaimUnassigned = useCallback(
    async (id: string, profileId: string) => {
      try {
        const claimed = await claimMeasurement(id, profileId);
        const targetName =
          profiles.find((p) => p.id === profileId)?.name || 'selected profile';
        addToast({
          variant: 'success',
          title: 'Reading claimed',
          message: `Assigned ${formatWeight(claimed.weightKg, unit)} to ${targetName}.`,
        });
        void refreshProfiles({ silent: true });
        if (profileId === selectedProfileId) {
          void refreshMeasurements({ silent: true });
        }
      } catch (err) {
        addToast({
          variant: 'error',
          title: 'Failed to claim reading',
          message: formatApiErrorMessage(err),
        });
      }
    },
    [
      addToast,
      claimMeasurement,
      profiles,
      refreshMeasurements,
      refreshProfiles,
      selectedProfileId,
      unit,
    ],
  );

  const handleDiscardUnassigned = useCallback(
    async (id: string) => {
      try {
        await discardMeasurement(id);
        addToast({
          variant: 'info',
          title: 'Reading discarded',
          message: 'The unassigned weigh-in has been removed.',
        });
      } catch (err) {
        addToast({
          variant: 'error',
          title: 'Failed to discard reading',
          message: formatApiErrorMessage(err),
        });
      }
    },
    [addToast, discardMeasurement],
  );

  const handleRenameDevice = useCallback(
    async (deviceId: string, displayName: string) => {
      const updated = await updateDevice(deviceId, { displayName });
      addToast({
        variant: 'success',
        title: 'Device updated',
        message: `Renamed module to "${updated.displayName}".`,
      });
    },
    [addToast, updateDevice],
  );

  const handleRecordHealthMetric = useCallback(
    async (payload: CreateHealthMetricRequest) => {
      const created = await recordMetric(payload);
      addToast({
        variant: 'success',
        title: 'Health metric recorded',
        message: `Saved ${created.value} ${created.unit}.`,
      });
    },
    [addToast, recordMetric],
  );

  const handleDeleteHealthMetric = useCallback(
    async (metricId: string) => {
      try {
        await deleteMetric(metricId);
        addToast({
          variant: 'info',
          title: 'Health metric deleted',
          message: 'The selected metric entry has been removed.',
        });
      } catch (err) {
        addToast({
          variant: 'error',
          title: 'Failed to delete health metric',
          message: formatApiErrorMessage(err),
        });
      }
    },
    [addToast, deleteMetric],
  );

  const closeModal = useCallback(() => setActiveModal(null), []);

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900">
      <header className="sticky top-0 z-30 border-b border-slate-200/80 bg-white/95 backdrop-blur-md">
        <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-4 px-4 py-3 sm:px-6 lg:px-8">
          <div className="flex items-center gap-3">
            <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-indigo-600 text-white shadow-sm">
              <Scale className="h-5 w-5" aria-hidden="true" />
            </div>
            <div>
              <h1 className="text-base font-bold tracking-tight text-slate-900 sm:text-lg">
                Smart Scale Dashboard
              </h1>
              <p className="text-xs text-slate-500">
                Biometric profile enrollment &amp; real-time IoMT analytics
              </p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2.5 sm:gap-3">
            <div
              title={`Real-time event stream status: ${connectionState}`}
              className={`inline-flex items-center gap-2 rounded-full border px-3 py-1 text-xs font-medium ${liveStyle.container}`}
            >
              <span
                className={`h-2 w-2 rounded-full ${liveStyle.dot}`}
                aria-hidden="true"
              />
              <Radio className="h-3.5 w-3.5" aria-hidden="true" />
              <span>{liveStyle.label}</span>
            </div>

            <UnitSwitch unit={unit} onChange={handleUnitChange} />

            <div className="flex items-center gap-2 rounded-full border border-slate-200 bg-slate-50 py-1 pl-3 pr-1.5 text-xs">
              <div className="flex flex-col leading-tight">
                <div className="flex items-center gap-1.5">
                  <span className="max-w-[160px] truncate font-medium text-slate-800">
                    {user.email}
                  </span>
                  <span
                    className={`rounded-full px-1.5 py-0.5 text-[10px] font-bold uppercase tracking-wide ${
                      user.role === 'ADMIN'
                        ? 'bg-indigo-100 text-indigo-700'
                        : 'bg-slate-200 text-slate-700'
                    }`}
                  >
                    {user.role}
                  </span>
                </div>
                <span className="max-w-[200px] truncate text-[11px] text-slate-500">
                  {user.householdName}
                </span>
              </div>

              <button
                type="button"
                disabled={isLoggingOut}
                onClick={() => void handleSignOut()}
                className="inline-flex items-center gap-1 rounded-full border border-slate-200 bg-white px-2.5 py-1.5 text-xs font-medium text-slate-700 transition-colors hover:border-rose-200 hover:bg-rose-50 hover:text-rose-700 focus:outline-none focus:ring-2 focus:ring-indigo-500 disabled:opacity-50"
              >
                <LogOut className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Sign Out</span>
              </button>
            </div>
          </div>
        </div>

        <div className="border-t border-slate-100 bg-slate-50/70">
          <div className="mx-auto flex max-w-7xl items-center px-4 py-2 sm:px-6 lg:px-8">
            <nav
              role="tablist"
              aria-label="Dashboard sections"
              className="inline-flex rounded-xl bg-slate-200/70 p-1"
            >
              <button
                type="button"
                role="tab"
                aria-selected={activeTab === 'overview'}
                onClick={() => setActiveTab('overview')}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-semibold transition-colors focus:outline-none focus:ring-2 focus:ring-indigo-500 ${
                  activeTab === 'overview'
                    ? 'bg-white text-indigo-700 shadow-sm'
                    : 'text-slate-600 hover:text-slate-900'
                }`}
              >
                <LayoutDashboard className="h-3.5 w-3.5" aria-hidden="true" />
                Overview
              </button>

              <button
                type="button"
                role="tab"
                aria-selected={activeTab === 'unassigned'}
                onClick={() => setActiveTab('unassigned')}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-semibold transition-colors focus:outline-none focus:ring-2 focus:ring-indigo-500 ${
                  activeTab === 'unassigned'
                    ? 'bg-white text-indigo-700 shadow-sm'
                    : 'text-slate-600 hover:text-slate-900'
                }`}
              >
                <Inbox className="h-3.5 w-3.5" aria-hidden="true" />
                <span>Unassigned</span>
                {unassigned.length > 0 && (
                  <span
                    aria-label={`${unassigned.length} unassigned readings`}
                    className="inline-flex min-w-[18px] items-center justify-center rounded-full bg-amber-500 px-1.5 py-0.5 text-[10px] font-bold leading-none text-white"
                  >
                    {unassigned.length}
                  </span>
                )}
              </button>

              <button
                type="button"
                role="tab"
                aria-selected={activeTab === 'devices'}
                onClick={() => setActiveTab('devices')}
                className={`inline-flex items-center gap-1.5 rounded-lg px-3.5 py-1.5 text-xs font-semibold transition-colors focus:outline-none focus:ring-2 focus:ring-indigo-500 ${
                  activeTab === 'devices'
                    ? 'bg-white text-indigo-700 shadow-sm'
                    : 'text-slate-600 hover:text-slate-900'
                }`}
              >
                <Cpu className="h-3.5 w-3.5" aria-hidden="true" />
                Devices
              </button>
            </nav>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-7xl space-y-6 px-4 py-6 sm:px-6 lg:px-8">
        {activeTab === 'overview' && (
          <>
            {profilesError ? (
              <section
                role="alert"
                className="flex flex-col items-center justify-center rounded-2xl border border-rose-200 bg-white p-10 text-center shadow-sm"
              >
                <div className="flex h-12 w-12 items-center justify-center rounded-full bg-rose-100 text-rose-600">
                  <AlertCircle className="h-6 w-6" aria-hidden="true" />
                </div>
                <h2 className="mt-4 text-base font-semibold text-slate-900">
                  Unable to load profiles
                </h2>
                <p className="mt-1 max-w-md text-sm text-slate-600">
                  {profilesError}
                </p>
                <button
                  type="button"
                  onClick={() => void refreshProfiles()}
                  className="mt-5 inline-flex items-center gap-2 rounded-xl bg-indigo-600 px-4 py-2 text-sm font-medium text-white shadow-sm hover:bg-indigo-700 focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2"
                >
                  <RefreshCw className="h-4 w-4" aria-hidden="true" />
                  Retry Connection
                </button>
              </section>
            ) : (
              <>
                <ProfileToolbar
                  profiles={profiles}
                  selectedProfile={selectedProfile}
                  isLoading={isLoadingProfiles}
                  onSelectProfile={setSelectedProfileId}
                  onCreateClick={() => setActiveModal({ type: 'createProfile' })}
                  onEditClick={(profile) =>
                    setActiveModal({ type: 'editProfile', profile })
                  }
                  onDeleteClick={(profile) =>
                    setActiveModal({ type: 'deleteProfile', profile })
                  }
                  onEnrollFacesClick={(profile) =>
                    setActiveModal({ type: 'enrollFace', profile })
                  }
                />

                {!isLoadingProfiles && !selectedProfile ? (
                  <section className="flex flex-col items-center justify-center rounded-2xl border border-dashed border-slate-300 bg-white px-6 py-16 text-center shadow-sm">
                    <div className="flex h-14 w-14 items-center justify-center rounded-2xl bg-indigo-50 text-indigo-600">
                      <UserPlus className="h-7 w-7" aria-hidden="true" />
                    </div>
                    <h2 className="mt-4 text-lg font-semibold text-slate-900">
                      Create your first biometric profile
                    </h2>
                    <p className="mt-1.5 max-w-md text-sm text-slate-500">
                      Add a household member and enroll 3–5 reference face
                      photos so the smart scale can automatically recognize and
                      log each weigh-in.
                    </p>
                    <button
                      type="button"
                      onClick={() => setActiveModal({ type: 'createProfile' })}
                      className="mt-6 inline-flex items-center gap-2 rounded-xl bg-indigo-600 px-5 py-2.5 text-sm font-medium text-white shadow-sm transition-colors hover:bg-indigo-700 focus:outline-none focus:ring-2 focus:ring-indigo-500 focus:ring-offset-2"
                    >
                      <UserPlus className="h-4 w-4" aria-hidden="true" />
                      Create Profile
                    </button>
                  </section>
                ) : selectedProfile ? (
                  <>
                    <KpiSummaryCards
                      measurements={measurements}
                      unit={unit}
                      isLoading={isLoadingMeasurements}
                    />

                    <div className="grid grid-cols-1 gap-6 lg:grid-cols-3">
                      <div className="lg:col-span-2">
                        <WeightTrendChart
                          measurements={measurements}
                          unit={unit}
                          isLoading={isLoadingMeasurements}
                        />
                      </div>
                      <div className="lg:col-span-1">
                        <EmbeddingsPanel
                          profile={selectedProfile}
                          embeddings={embeddings}
                          isLoading={isLoadingEmbeddings}
                          error={embeddingsError}
                          onRetry={() => void refreshEmbeddings()}
                          onOpenEnrollModal={() =>
                            setActiveModal({
                              type: 'enrollFace',
                              profile: selectedProfile,
                            })
                          }
                          onDeleteEmbedding={handleDeleteEmbedding}
                        />
                      </div>
                    </div>

                    <MeasurementsTable
                      measurements={measurements}
                      unit={unit}
                      isLoading={isLoadingMeasurements}
                      error={measurementsError}
                      onRetry={() => void refreshMeasurements()}
                      onAddManualClick={() =>
                        setActiveModal({
                          type: 'manualMeasurement',
                          profile: selectedProfile,
                        })
                      }
                      onDeleteClick={(measurement) =>
                        setActiveModal({
                          type: 'deleteMeasurement',
                          measurement,
                        })
                      }
                    />

                    <HealthMetricsSection
                      profile={selectedProfile}
                      metrics={metrics}
                      selectedMetricType={selectedMetricType}
                      onSelectMetricType={setSelectedMetricType}
                      isLoading={isLoadingMetrics}
                      error={metricsError}
                      onRetry={() => void refreshMetrics()}
                      onRecordMetric={handleRecordHealthMetric}
                      onDeleteMetric={handleDeleteHealthMetric}
                    />
                  </>
                ) : null}
              </>
            )}
          </>
        )}

        {activeTab === 'unassigned' && (
          <UnassignedQueueView
            items={unassigned}
            profiles={profiles}
            unit={unit}
            isLoading={isLoadingUnassigned}
            error={unassignedError}
            onRetry={() => void refreshUnassigned()}
            onClaim={handleClaimUnassigned}
            onDiscard={handleDiscardUnassigned}
          />
        )}

        {activeTab === 'devices' && (
          <DevicesView
            devices={devices}
            topologyTree={topologyTree}
            isLoadingTree={isLoadingTree}
            treeError={treeError}
            onRefreshTree={() => void refreshTree()}
            isAdmin={user.role === 'ADMIN'}
            isLoading={isLoadingDevices}
            error={devicesError}
            onRetry={() => void refreshDevices()}
            onRenameDevice={handleRenameDevice}
          />
        )}
      </main>

      <CreateProfileModal
        isOpen={activeModal?.type === 'createProfile'}
        onClose={closeModal}
        onCreateProfile={createProfile}
        onEnrollPhoto={enrollPhoto}
        onComplete={(profile, enrolledCount) => {
          addToast({
            variant: 'success',
            title: `Profile "${profile.name}" ready`,
            message:
              enrolledCount > 0
                ? `${enrolledCount} reference ${
                    enrolledCount === 1 ? 'photo' : 'photos'
                  } enrolled.`
                : 'You can enroll face photos at any time.',
          });
          void refreshProfiles({ selectId: profile.id, silent: true });
          void refreshEmbeddings({ profileId: profile.id, silent: true });
        }}
      />

      <EditProfileModal
        profile={activeModal?.type === 'editProfile' ? activeModal.profile : null}
        onClose={closeModal}
        onUpdateProfile={updateProfile}
        onSuccess={(updated) => {
          addToast({
            variant: 'success',
            title: 'Profile updated',
            message: `Renamed profile to "${updated.name}".`,
          });
        }}
      />

      <DeleteProfileModal
        profile={
          activeModal?.type === 'deleteProfile' ? activeModal.profile : null
        }
        onClose={closeModal}
        onDeleteProfile={deleteProfile}
        onSuccess={(deleted) => {
          addToast({
            variant: 'info',
            title: 'Profile deleted',
            message: `"${deleted.name}" and its associated data were removed.`,
          });
        }}
      />

      <FaceEnrollmentModal
        profile={activeModal?.type === 'enrollFace' ? activeModal.profile : null}
        onClose={closeModal}
        onEnrollPhoto={enrollPhoto}
        onEnrolled={(count) => {
          addToast({
            variant: 'success',
            title: 'Face enrollment complete',
            message: `${count} new face ${
              count === 1 ? 'embedding' : 'embeddings'
            } saved.`,
          });
          void refreshProfiles({ silent: true });
          void refreshEmbeddings({
            profileId:
              activeModal?.type === 'enrollFace'
                ? activeModal.profile.id
                : selectedProfileId,
            silent: true,
          });
        }}
      />

      <ManualMeasurementModal
        profile={
          activeModal?.type === 'manualMeasurement' ? activeModal.profile : null
        }
        unit={unit}
        onClose={closeModal}
        onCreateMeasurement={addManualMeasurement}
        onSuccess={(created) => {
          addToast({
            variant: 'success',
            title: 'Measurement recorded',
            message: `Saved ${formatWeight(created.weightKg, unit)}.`,
          });
          void refreshProfiles({ silent: true });
        }}
      />

      <DeleteMeasurementModal
        measurement={
          activeModal?.type === 'deleteMeasurement'
            ? activeModal.measurement
            : null
        }
        unit={unit}
        onClose={closeModal}
        onDeleteMeasurement={deleteMeasurement}
        onSuccess={() => {
          addToast({
            variant: 'info',
            title: 'Measurement deleted',
            message: 'The weight entry has been removed.',
          });
          void refreshProfiles({ silent: true });
        }}
      />

      <ToastContainer toasts={toasts} onDismiss={dismissToast} />
    </div>
  );
}

export function App() {
  const { user, isAuthenticated, isInitializing, logout } = useAuth();

  if (isInitializing) {
    return (
      <div
        className="flex min-h-screen flex-col items-center justify-center bg-slate-50 text-slate-600"
        aria-busy="true"
      >
        <div className="flex h-12 w-12 items-center justify-center rounded-2xl bg-indigo-600 text-white shadow-sm">
          <Scale className="h-6 w-6 animate-pulse" aria-hidden="true" />
        </div>
        <p className="mt-4 text-sm font-medium text-slate-600">
          Restoring session...
        </p>
      </div>
    );
  }

  if (!isAuthenticated || !user) {
    return <LoginView />;
  }

  return <AuthenticatedDashboard user={user} onLogout={logout} />;
}

export default App;
