import { useMemo, useState, type FormEvent } from 'react';
import {
  AlertCircle,
  Check,
  Clock,
  Cpu,
  FolderTree,
  Layers,
  LayoutGrid,
  Pencil,
  RefreshCw,
  Server,
  Wifi,
  WifiOff,
  X,
} from 'lucide-react';
import { formatApiErrorMessage } from '../../api/client';
import type {
  ClusterTreeNodeResponse,
  DeviceModuleResponse,
} from '../../types/api';
import { formatDateTime } from '../../utils/dates';
import { TopologyTreeView } from './TopologyTreeView';

export interface DevicesViewProps {
  devices: DeviceModuleResponse[];
  topologyTree?: ClusterTreeNodeResponse[];
  isLoadingTree?: boolean;
  treeError?: string | null;
  onRefreshTree?: () => void;
  isAdmin: boolean;
  isLoading: boolean;
  error: string | null;
  onRetry: () => void;
  onRenameDevice: (deviceId: string, displayName: string) => Promise<void>;
}

interface ClusterGroup {
  clusterId: string;
  clusterSlug: string;
  clusterName: string;
  devices: DeviceModuleResponse[];
}

function formatCapabilityValue(value: unknown): string {
  if (Array.isArray(value)) {
    return value.map(String).join(', ');
  }
  if (value && typeof value === 'object') {
    return JSON.stringify(value);
  }
  return String(value);
}

export function DevicesView({
  devices,
  topologyTree = [],
  isLoadingTree = false,
  treeError = null,
  onRefreshTree,
  isAdmin,
  isLoading,
  error,
  onRetry,
  onRenameDevice,
}: DevicesViewProps) {
  const [viewMode, setViewMode] = useState<'cards' | 'tree'>('cards');
  const [editingDeviceId, setEditingDeviceId] = useState<string | null>(null);
  const [draftName, setDraftName] = useState('');
  const [renameError, setRenameError] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false);

  const clusterGroups = useMemo<ClusterGroup[]>(() => {
    const map = new Map<string, ClusterGroup>();
    for (const device of devices) {
      const existing = map.get(device.clusterId);
      if (existing) {
        existing.devices.push(device);
      } else {
        map.set(device.clusterId, {
          clusterId: device.clusterId,
          clusterSlug: device.clusterSlug,
          clusterName: device.clusterName,
          devices: [device],
        });
      }
    }
    return Array.from(map.values())
      .map((group) => ({
        ...group,
        devices: [...group.devices].sort((a, b) =>
          a.displayName.localeCompare(b.displayName),
        ),
      }))
      .sort((a, b) => a.clusterName.localeCompare(b.clusterName));
  }, [devices]);

  const onlineCount = useMemo(
    () => devices.filter((d) => d.status === 'online').length,
    [devices],
  );
  const offlineCount = devices.length - onlineCount;

  const startEditing = (device: DeviceModuleResponse) => {
    setEditingDeviceId(device.deviceId);
    setDraftName(device.displayName);
    setRenameError(null);
  };

  const cancelEditing = () => {
    setEditingDeviceId(null);
    setDraftName('');
    setRenameError(null);
  };

  const handleRenameSubmit = async (
    event: FormEvent<HTMLFormElement>,
    deviceId: string,
  ) => {
    event.preventDefault();
    const trimmed = draftName.trim();
    if (!trimmed) {
      setRenameError('Display name cannot be empty.');
      return;
    }

    setIsSaving(true);
    setRenameError(null);
    try {
      await onRenameDevice(deviceId, trimmed);
      setEditingDeviceId(null);
      setDraftName('');
    } catch (err) {
      setRenameError(
        formatApiErrorMessage(err, 'Failed to rename device module.'),
      );
    } finally {
      setIsSaving(false);
    }
  };

  return (
    <div className="space-y-6">
      <section
        aria-label="Device fleet overview"
        className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm"
      >
        <div className="flex flex-wrap items-center justify-between gap-4">
          <div className="flex items-center gap-3">
            <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-indigo-50 text-indigo-600">
              <Server className="h-5 w-5" aria-hidden="true" />
            </div>
            <div>
              <h2 className="text-base font-semibold text-slate-900">
                Registered Edge Modules
              </h2>
              <p className="text-xs text-slate-500">
                Live presence tracked via MQTT birth and LWT heartbeats across
                clusters
              </p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2.5">
            <div
              role="tablist"
              aria-label="Devices display mode"
              className="inline-flex rounded-xl border border-slate-200 bg-slate-50 p-0.5"
            >
              <button
                type="button"
                role="tab"
                aria-selected={viewMode === 'cards'}
                onClick={() => setViewMode('cards')}
                className={`inline-flex items-center gap-1.5 rounded-lg px-2.5 py-1 text-xs font-medium transition-colors ${
                  viewMode === 'cards'
                    ? 'bg-white text-indigo-700 shadow-sm'
                    : 'text-slate-600 hover:text-slate-900'
                }`}
              >
                <LayoutGrid className="h-3.5 w-3.5" aria-hidden="true" />
                Cards
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={viewMode === 'tree'}
                onClick={() => setViewMode('tree')}
                className={`inline-flex items-center gap-1.5 rounded-lg px-2.5 py-1 text-xs font-medium transition-colors ${
                  viewMode === 'tree'
                    ? 'bg-white text-indigo-700 shadow-sm'
                    : 'text-slate-600 hover:text-slate-900'
                }`}
              >
                <FolderTree className="h-3.5 w-3.5" aria-hidden="true" />
                Topology Tree
              </button>
            </div>
            <span className="inline-flex items-center gap-1.5 rounded-full border border-emerald-200 bg-emerald-50 px-3 py-1 text-xs font-medium text-emerald-700">
              <span
                className="h-2 w-2 rounded-full bg-emerald-500"
                aria-hidden="true"
              />
              {onlineCount} online
            </span>
            <span className="inline-flex items-center gap-1.5 rounded-full border border-slate-200 bg-slate-100 px-3 py-1 text-xs font-medium text-slate-600">
              <span
                className="h-2 w-2 rounded-full bg-slate-400"
                aria-hidden="true"
              />
              {offlineCount} offline
            </span>
            <button
              type="button"
              onClick={() => {
                onRetry();
                onRefreshTree?.();
              }}
              disabled={isLoading || isLoadingTree}
              className="inline-flex items-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3 py-1.5 text-xs font-medium text-slate-700 shadow-sm transition-colors hover:bg-slate-50 focus:outline-none focus:ring-2 focus:ring-indigo-500 disabled:opacity-50"
            >
              <RefreshCw
                className={`h-3.5 w-3.5 ${isLoading || isLoadingTree ? 'animate-spin' : ''}`}
                aria-hidden="true"
              />
              Refresh
            </button>
          </div>
        </div>
      </section>

      {viewMode === 'tree' ? (
        <TopologyTreeView
          tree={topologyTree}
          devices={devices}
          isLoading={isLoadingTree}
          error={treeError}
          onRetry={() => (onRefreshTree ? onRefreshTree() : onRetry())}
        />
      ) : isLoading ? (
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2" aria-busy="true">
          {[0, 1, 2, 3].map((idx) => (
            <div
              key={idx}
              className="h-44 animate-pulse rounded-2xl border border-slate-200 bg-white p-5"
            />
          ))}
        </div>
      ) : error ? (
        <section
          role="alert"
          className="flex flex-col items-center justify-center rounded-2xl border border-rose-200 bg-white p-10 text-center shadow-sm"
        >
          <AlertCircle className="h-7 w-7 text-rose-500" aria-hidden="true" />
          <h3 className="mt-3 text-sm font-semibold text-slate-900">
            Unable to load devices
          </h3>
          <p className="mt-1 max-w-md text-xs text-slate-600">{error}</p>
          <button
            type="button"
            onClick={onRetry}
            className="mt-4 inline-flex items-center gap-1.5 rounded-xl bg-indigo-600 px-4 py-2 text-xs font-medium text-white hover:bg-indigo-700"
          >
            <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
            Retry
          </button>
        </section>
      ) : clusterGroups.length === 0 ? (
        <section className="flex flex-col items-center justify-center rounded-2xl border border-dashed border-slate-300 bg-white px-6 py-16 text-center shadow-sm">
          <div className="flex h-12 w-12 items-center justify-center rounded-2xl bg-slate-100 text-slate-500">
            <Cpu className="h-6 w-6" aria-hidden="true" />
          </div>
          <h3 className="mt-3 text-sm font-semibold text-slate-900">
            No edge modules registered yet
          </h3>
          <p className="mt-1 max-w-md text-xs text-slate-500">
            Edge devices automatically register when they publish their MQTT
            status heartbeat to the broker.
          </p>
        </section>
      ) : (
        <div className="space-y-6">
          {clusterGroups.map((group) => (
            <section
              key={group.clusterId}
              aria-label={`Cluster ${group.clusterName}`}
              className="space-y-3"
            >
              <div className="flex flex-wrap items-center gap-2">
                <Layers
                  className="h-4 w-4 text-indigo-600"
                  aria-hidden="true"
                />
                <h3 className="text-sm font-semibold text-slate-900">
                  {group.clusterName}
                </h3>
                <span className="rounded-md bg-slate-200/70 px-2 py-0.5 font-mono text-[11px] font-medium text-slate-600">
                  {group.clusterSlug}
                </span>
                <span className="text-xs text-slate-500">
                  ({group.devices.length}{' '}
                  {group.devices.length === 1 ? 'module' : 'modules'})
                </span>
              </div>

              <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
                {group.devices.map((device) => {
                  const isOnline = device.status === 'online';
                  const isEditing = editingDeviceId === device.deviceId;
                  const capabilityEntries = Object.entries(
                    device.capabilities || {},
                  );

                  return (
                    <article
                      key={device.id}
                      className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm transition-shadow hover:shadow-md"
                    >
                      <div className="flex items-start justify-between gap-3">
                        <div className="min-w-0 flex-1">
                          {isEditing ? (
                            <form
                              onSubmit={(e) =>
                                void handleRenameSubmit(e, device.deviceId)
                              }
                              className="space-y-2"
                            >
                              <div className="flex items-center gap-1.5">
                                <input
                                  type="text"
                                  aria-label={`Rename ${device.deviceId}`}
                                  value={draftName}
                                  maxLength={100}
                                  disabled={isSaving}
                                  onChange={(e) => setDraftName(e.target.value)}
                                  className="w-full rounded-lg border border-indigo-300 px-2.5 py-1 text-sm font-semibold text-slate-900 focus:border-indigo-500 focus:outline-none focus:ring-2 focus:ring-indigo-500/20"
                                />
                                <button
                                  type="submit"
                                  disabled={isSaving}
                                  aria-label="Save device name"
                                  className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-indigo-600 text-white hover:bg-indigo-700 disabled:opacity-50"
                                >
                                  <Check className="h-4 w-4" />
                                </button>
                                <button
                                  type="button"
                                  disabled={isSaving}
                                  onClick={cancelEditing}
                                  aria-label="Cancel rename"
                                  className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border border-slate-200 bg-white text-slate-600 hover:bg-slate-50"
                                >
                                  <X className="h-4 w-4" />
                                </button>
                              </div>
                              {renameError && (
                                <p className="text-xs text-rose-600">
                                  {renameError}
                                </p>
                              )}
                            </form>
                          ) : (
                            <div className="flex items-center gap-2">
                              <h4 className="truncate text-base font-semibold text-slate-900">
                                {device.displayName}
                              </h4>
                              {isAdmin && (
                                <button
                                  type="button"
                                  onClick={() => startEditing(device)}
                                  aria-label={`Rename ${device.displayName}`}
                                  title="Rename device"
                                  className="inline-flex h-7 w-7 items-center justify-center rounded-lg text-slate-400 transition-colors hover:bg-slate-100 hover:text-indigo-600 focus:outline-none focus:ring-2 focus:ring-indigo-500"
                                >
                                  <Pencil className="h-3.5 w-3.5" />
                                </button>
                              )}
                            </div>
                          )}
                          <p className="mt-0.5 font-mono text-xs text-slate-500">
                            {device.deviceId}
                          </p>
                        </div>

                        <span
                          className={`inline-flex shrink-0 items-center gap-1.5 rounded-full border px-2.5 py-1 text-xs font-semibold ${
                            isOnline
                              ? 'border-emerald-200 bg-emerald-50 text-emerald-700'
                              : 'border-slate-200 bg-slate-100 text-slate-600'
                          }`}
                        >
                          {isOnline ? (
                            <Wifi
                              className="h-3.5 w-3.5 text-emerald-600"
                              aria-hidden="true"
                            />
                          ) : (
                            <WifiOff
                              className="h-3.5 w-3.5 text-slate-400"
                              aria-hidden="true"
                            />
                          )}
                          <span>{device.status}</span>
                        </span>
                      </div>

                      <dl className="mt-4 grid grid-cols-2 gap-3 border-t border-slate-100 pt-3 text-xs">
                        <div>
                          <dt className="text-slate-400">Module Type</dt>
                          <dd className="mt-0.5 font-medium text-slate-700">
                            <span className="inline-flex items-center rounded-md bg-indigo-50 px-2 py-0.5 text-[11px] font-semibold text-indigo-700">
                              {device.deviceType}
                            </span>
                          </dd>
                        </div>
                        <div>
                          <dt className="text-slate-400">Firmware</dt>
                          <dd className="mt-0.5 font-mono font-medium text-slate-700">
                            {device.firmwareVersion || '—'}
                          </dd>
                        </div>
                        <div className="col-span-2">
                          <dt className="text-slate-400">Last Heartbeat</dt>
                          <dd className="mt-0.5 inline-flex items-center gap-1 font-medium text-slate-700">
                            <Clock
                              className="h-3.5 w-3.5 text-slate-400"
                              aria-hidden="true"
                            />
                            {device.lastSeenAt
                              ? formatDateTime(device.lastSeenAt)
                              : 'Never seen'}
                          </dd>
                        </div>
                      </dl>

                      {capabilityEntries.length > 0 && (
                        <div className="mt-3 flex flex-wrap gap-1.5 border-t border-slate-100 pt-3">
                          {capabilityEntries.map(([key, val]) => (
                            <span
                              key={key}
                              className="inline-flex items-center rounded-md bg-slate-100 px-2 py-0.5 text-[11px] text-slate-600"
                            >
                              <span className="font-medium text-slate-700">
                                {key}:
                              </span>
                              &nbsp;{formatCapabilityValue(val)}
                            </span>
                          ))}
                        </div>
                      )}
                    </article>
                  );
                })}
              </div>
            </section>
          ))}
        </div>
      )}
    </div>
  );
}
