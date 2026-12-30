import { useMemo, useState } from 'react';
import {
  AlertCircle,
  Building2,
  ChevronDown,
  ChevronRight,
  Cpu,
  DoorOpen,
  FolderTree,
  Globe2,
  Layers,
  MapPin,
  RefreshCw,
  Wifi,
  WifiOff,
} from 'lucide-react';
import type {
  ClusterTreeNodeResponse,
  DeviceModuleResponse,
} from '../../types/api';

export interface TopologyTreeViewProps {
  tree: ClusterTreeNodeResponse[];
  devices: DeviceModuleResponse[];
  isLoading: boolean;
  error: string | null;
  onRetry: () => void;
}

const NODE_TYPE_STYLES: Record<string, string> = {
  SITE: 'bg-violet-50 text-violet-700 border-violet-200',
  BUILDING: 'bg-sky-50 text-sky-700 border-sky-200',
  FLOOR: 'bg-indigo-50 text-indigo-700 border-indigo-200',
  WARD: 'bg-amber-50 text-amber-700 border-amber-200',
  ROOM: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  CLUSTER: 'bg-slate-100 text-slate-700 border-slate-200',
};

function renderNodeIcon(nodeType: string) {
  switch (nodeType.toUpperCase()) {
    case 'SITE':
      return <Globe2 className="h-4 w-4 text-violet-600" aria-hidden="true" />;
    case 'BUILDING':
      return <Building2 className="h-4 w-4 text-sky-600" aria-hidden="true" />;
    case 'FLOOR':
      return <Layers className="h-4 w-4 text-indigo-600" aria-hidden="true" />;
    case 'WARD':
      return <MapPin className="h-4 w-4 text-amber-600" aria-hidden="true" />;
    case 'ROOM':
      return <DoorOpen className="h-4 w-4 text-emerald-600" aria-hidden="true" />;
    default:
      return <FolderTree className="h-4 w-4 text-slate-600" aria-hidden="true" />;
  }
}

function collectAllNodeIds(nodes: ClusterTreeNodeResponse[]): Set<string> {
  const ids = new Set<string>();
  const walk = (items: ClusterTreeNodeResponse[]) => {
    for (const item of items) {
      ids.add(item.id);
      if (item.children.length > 0) {
        walk(item.children);
      }
    }
  };
  walk(nodes);
  return ids;
}

interface TreeNodeItemProps {
  node: ClusterTreeNodeResponse;
  depth: number;
  expandedIds: Set<string>;
  devicesByClusterId: Map<string, DeviceModuleResponse[]>;
  onToggle: (nodeId: string) => void;
}

function TreeNodeItem({
  node,
  depth,
  expandedIds,
  devicesByClusterId,
  onToggle,
}: TreeNodeItemProps) {
  const directDevices = devicesByClusterId.get(node.id) ?? [];
  const hasChildren = node.children.length > 0 || directDevices.length > 0;
  const isExpanded = expandedIds.has(node.id);
  const badgeStyle =
    NODE_TYPE_STYLES[node.nodeType.toUpperCase()] ?? NODE_TYPE_STYLES.CLUSTER;

  return (
    <li role="treeitem" aria-expanded={hasChildren ? isExpanded : undefined}>
      <div
        className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-slate-200 bg-white px-3 py-2.5 transition-colors hover:border-indigo-200 hover:bg-indigo-50/20"
        style={{ marginLeft: depth > 0 ? `${Math.min(depth, 6) * 1.25}rem` : undefined }}
      >
        <div className="flex min-w-0 items-center gap-2">
          {hasChildren ? (
            <button
              type="button"
              onClick={() => onToggle(node.id)}
              aria-label={`${isExpanded ? 'Collapse' : 'Expand'} ${node.name}`}
              className="inline-flex h-6 w-6 shrink-0 items-center justify-center rounded-md text-slate-500 hover:bg-slate-100 hover:text-slate-800 focus:outline-none focus:ring-2 focus:ring-indigo-500"
            >
              {isExpanded ? (
                <ChevronDown className="h-4 w-4" aria-hidden="true" />
              ) : (
                <ChevronRight className="h-4 w-4" aria-hidden="true" />
              )}
            </button>
          ) : (
            <span className="inline-block h-6 w-6 shrink-0" aria-hidden="true" />
          )}

          {renderNodeIcon(node.nodeType)}

          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-2">
              <span className="truncate text-sm font-semibold text-slate-900">
                {node.name}
              </span>
              <span
                className={`inline-flex items-center rounded-md border px-1.5 py-0.5 text-[10px] font-semibold uppercase tracking-wide ${badgeStyle}`}
              >
                {node.nodeType}
              </span>
              <span className="rounded bg-slate-100 px-1.5 py-0.5 font-mono text-[11px] text-slate-600">
                {node.slug}
              </span>
            </div>
            {node.location && (
              <p className="mt-0.5 truncate text-xs text-slate-500">
                {node.location}
              </p>
            )}
          </div>
        </div>

        <div className="flex shrink-0 items-center gap-2 text-xs">
          <span
            className="inline-flex items-center gap-1 rounded-full border border-emerald-200 bg-emerald-50 px-2.5 py-0.5 font-medium text-emerald-700"
            title="Online modules in subtree"
          >
            <span
              className="h-1.5 w-1.5 rounded-full bg-emerald-500"
              aria-hidden="true"
            />
            {node.onlineDeviceCount} online
          </span>
          <span
            className="inline-flex items-center gap-1 rounded-full border border-slate-200 bg-slate-50 px-2.5 py-0.5 font-medium text-slate-600"
            title="Total modules in subtree"
          >
            {node.subtreeDeviceCount}{' '}
            {node.subtreeDeviceCount === 1 ? 'module' : 'modules'}
          </span>
        </div>
      </div>

      {hasChildren && isExpanded && (
        <ul role="group" className="mt-2 space-y-2">
          {node.children.map((child) => (
            <TreeNodeItem
              key={child.id}
              node={child}
              depth={depth + 1}
              expandedIds={expandedIds}
              devicesByClusterId={devicesByClusterId}
              onToggle={onToggle}
            />
          ))}

          {directDevices.map((device) => {
            const isOnline = device.status === 'online';
            return (
              <li
                key={device.id}
                role="treeitem"
                className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-dashed border-slate-200 bg-slate-50/70 px-3 py-2 text-xs"
                style={{
                  marginLeft: `${Math.min(depth + 1, 6) * 1.25}rem`,
                }}
              >
                <div className="flex min-w-0 items-center gap-2">
                  <Cpu
                    className="h-3.5 w-3.5 shrink-0 text-slate-500"
                    aria-hidden="true"
                  />
                  <span className="truncate font-medium text-slate-800">
                    {device.displayName}
                  </span>
                  <span className="font-mono text-[11px] text-slate-500">
                    {device.deviceId}
                  </span>
                  <span className="rounded bg-indigo-50 px-1.5 py-0.5 text-[10px] font-semibold text-indigo-700">
                    {device.deviceType}
                  </span>
                </div>

                <span
                  className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[11px] font-semibold ${
                    isOnline
                      ? 'border-emerald-200 bg-emerald-50 text-emerald-700'
                      : 'border-slate-200 bg-white text-slate-500'
                  }`}
                >
                  {isOnline ? (
                    <Wifi className="h-3 w-3 text-emerald-600" aria-hidden="true" />
                  ) : (
                    <WifiOff className="h-3 w-3 text-slate-400" aria-hidden="true" />
                  )}
                  {device.status}
                </span>
              </li>
            );
          })}
        </ul>
      )}
    </li>
  );
}

export function TopologyTreeView({
  tree,
  devices,
  isLoading,
  error,
  onRetry,
}: TopologyTreeViewProps) {
  const allNodeIds = useMemo(() => collectAllNodeIds(tree), [tree]);
  const [expandedIds, setExpandedIds] = useState<Set<string>>(() =>
    collectAllNodeIds(tree),
  );

  // Ensure newly loaded roots are expanded by default when user hasn't collapsed all
  const effectiveExpandedIds = useMemo(() => {
    if (expandedIds.size === 0 && allNodeIds.size > 0) {
      return expandedIds;
    }
    return expandedIds;
  }, [expandedIds, allNodeIds.size]);

  const devicesByClusterId = useMemo(() => {
    const map = new Map<string, DeviceModuleResponse[]>();
    for (const device of devices) {
      const existing = map.get(device.clusterId);
      if (existing) {
        existing.push(device);
      } else {
        map.set(device.clusterId, [device]);
      }
    }
    for (const list of map.values()) {
      list.sort((a, b) => a.displayName.localeCompare(b.displayName));
    }
    return map;
  }, [devices]);

  const handleToggle = (nodeId: string) => {
    setExpandedIds((prev) => {
      const next = new Set(prev);
      if (next.has(nodeId)) {
        next.delete(nodeId);
      } else {
        next.add(nodeId);
      }
      return next;
    });
  };

  const handleExpandAll = () => {
    setExpandedIds(new Set(allNodeIds));
  };

  const handleCollapseAll = () => {
    setExpandedIds(new Set());
  };

  if (isLoading) {
    return (
      <div className="space-y-3" aria-busy="true">
        {[0, 1, 2].map((idx) => (
          <div
            key={idx}
            className="h-14 animate-pulse rounded-xl border border-slate-200 bg-white"
          />
        ))}
      </div>
    );
  }

  if (error) {
    return (
      <section
        role="alert"
        className="flex flex-col items-center justify-center rounded-2xl border border-rose-200 bg-white p-10 text-center shadow-sm"
      >
        <AlertCircle className="h-7 w-7 text-rose-500" aria-hidden="true" />
        <h3 className="mt-3 text-sm font-semibold text-slate-900">
          Unable to load topology tree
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
    );
  }

  if (tree.length === 0) {
    return (
      <section className="flex flex-col items-center justify-center rounded-2xl border border-dashed border-slate-300 bg-white px-6 py-16 text-center shadow-sm">
        <div className="flex h-12 w-12 items-center justify-center rounded-2xl bg-slate-100 text-slate-500">
          <FolderTree className="h-6 w-6" aria-hidden="true" />
        </div>
        <h3 className="mt-3 text-sm font-semibold text-slate-900">
          No topology zones configured yet
        </h3>
        <p className="mt-1 max-w-md text-xs text-slate-500">
          Create sites, floors, rooms, or clusters to explore your hierarchical
          IoMT deployment tree.
        </p>
      </section>
    );
  }

  return (
    <section
      aria-label="Topology tree explorer"
      className="space-y-4 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm"
    >
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h3 className="text-sm font-semibold text-slate-900">
            Topology Explorer
          </h3>
          <p className="text-xs text-slate-500">
            Site → Floor → Room → Modules hierarchy with subtree rollups
          </p>
        </div>

        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={handleExpandAll}
            className="rounded-lg border border-slate-200 bg-white px-2.5 py-1 text-xs font-medium text-slate-700 hover:bg-slate-50"
          >
            Expand all
          </button>
          <button
            type="button"
            onClick={handleCollapseAll}
            className="rounded-lg border border-slate-200 bg-white px-2.5 py-1 text-xs font-medium text-slate-700 hover:bg-slate-50"
          >
            Collapse all
          </button>
        </div>
      </div>

      <ul role="tree" aria-label="Cluster hierarchy" className="space-y-2">
        {tree.map((node) => (
          <TreeNodeItem
            key={node.id}
            node={node}
            depth={0}
            expandedIds={effectiveExpandedIds}
            devicesByClusterId={devicesByClusterId}
            onToggle={handleToggle}
          />
        ))}
      </ul>
    </section>
  );
}
