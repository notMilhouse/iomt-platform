import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import type {
  ClusterTreeNodeResponse,
  DeviceModuleResponse,
} from '../../types/api';
import { TopologyTreeView } from './TopologyTreeView';

const mockTree: ClusterTreeNodeResponse[] = [
  {
    id: 'site-1',
    slug: 'general-hospital',
    name: 'General Hospital',
    location: 'Downtown Campus',
    nodeType: 'SITE',
    path: '/general-hospital',
    directDeviceCount: 0,
    subtreeDeviceCount: 2,
    onlineDeviceCount: 1,
    children: [
      {
        id: 'floor-1',
        slug: 'floor-1',
        name: 'Floor 1',
        location: null,
        nodeType: 'FLOOR',
        path: '/general-hospital/floor-1',
        directDeviceCount: 0,
        subtreeDeviceCount: 2,
        onlineDeviceCount: 1,
        children: [
          {
            id: 'room-101',
            slug: 'room-101',
            name: 'Room 101',
            location: 'North Wing',
            nodeType: 'ROOM',
            path: '/general-hospital/floor-1/room-101',
            directDeviceCount: 2,
            subtreeDeviceCount: 2,
            onlineDeviceCount: 1,
            children: [],
          },
        ],
      },
    ],
  },
];

const mockDevices: DeviceModuleResponse[] = [
  {
    id: 'dev-row-1',
    clusterId: 'room-101',
    clusterSlug: 'room-101',
    clusterName: 'Room 101',
    deviceId: 'scale-01',
    displayName: 'Bedside Scale 01',
    deviceType: 'SCALE',
    capabilities: {},
    firmwareVersion: '1.2.0',
    status: 'online',
    lastSeenAt: '2026-12-30T12:00:00Z',
    createdAt: '2026-12-01T12:00:00Z',
  },
  {
    id: 'dev-row-2',
    clusterId: 'room-101',
    clusterSlug: 'room-101',
    clusterName: 'Room 101',
    deviceId: 'bp-01',
    displayName: 'BP Monitor 01',
    deviceType: 'BLOOD_PRESSURE',
    capabilities: {},
    firmwareVersion: '1.0.0',
    status: 'offline',
    lastSeenAt: null,
    createdAt: '2026-12-01T12:00:00Z',
  },
];

describe('TopologyTreeView', () => {
  it('renders Site -> Floor -> Room -> Modules hierarchy', () => {
    render(
      <TopologyTreeView
        tree={mockTree}
        devices={mockDevices}
        isLoading={false}
        error={null}
        onRetry={vi.fn()}
      />,
    );

    expect(screen.getByText('General Hospital')).toBeInTheDocument();
    expect(screen.getByText('Floor 1')).toBeInTheDocument();
    expect(screen.getByText('Room 101')).toBeInTheDocument();
    expect(screen.getByText('Bedside Scale 01')).toBeInTheDocument();
    expect(screen.getByText('BP Monitor 01')).toBeInTheDocument();
  });

  it('toggles node collapse and expand all', () => {
    render(
      <TopologyTreeView
        tree={mockTree}
        devices={mockDevices}
        isLoading={false}
        error={null}
        onRetry={vi.fn()}
      />,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Collapse General Hospital' }));
    expect(screen.queryByText('Floor 1')).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Expand all' }));
    expect(screen.getByText('Floor 1')).toBeInTheDocument();
    expect(screen.getByText('Bedside Scale 01')).toBeInTheDocument();
  });

  it('shows error state and triggers retry', () => {
    const onRetry = vi.fn();
    render(
      <TopologyTreeView
        tree={[]}
        devices={[]}
        isLoading={false}
        error="Network error"
        onRetry={onRetry}
      />,
    );

    expect(screen.getByText('Unable to load topology tree')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Retry' }));
    expect(onRetry).toHaveBeenCalledTimes(1);
  });

  it('shows empty state when no topology nodes exist', () => {
    render(
      <TopologyTreeView
        tree={[]}
        devices={[]}
        isLoading={false}
        error={null}
        onRetry={vi.fn()}
      />,
    );

    expect(screen.getByText('No topology zones configured yet')).toBeInTheDocument();
  });
});
