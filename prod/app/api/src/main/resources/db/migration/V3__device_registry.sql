-- Cluster topology and edge IoMT device registry

CREATE TABLE cluster (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id UUID NOT NULL REFERENCES household (id) ON DELETE CASCADE,
    slug VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(100) NOT NULL,
    location VARCHAR(200),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_cluster_household_id ON cluster (household_id);

INSERT INTO cluster (id, household_id, slug, name, location)
VALUES (
    '00000000-0000-0000-0000-000000000010',
    '00000000-0000-0000-0000-000000000001',
    'home-main',
    'Home Main',
    'Primary Location'
)
ON CONFLICT (slug) DO NOTHING;

CREATE TABLE device_module (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    cluster_id UUID NOT NULL REFERENCES cluster (id) ON DELETE CASCADE,
    device_id VARCHAR(64) NOT NULL UNIQUE,
    display_name VARCHAR(100) NOT NULL,
    device_type VARCHAR(32) NOT NULL,
    capabilities_json TEXT NOT NULL DEFAULT '{}',
    firmware_version VARCHAR(64),
    status VARCHAR(16) NOT NULL DEFAULT 'offline',
    last_seen_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_device_module_cluster_id ON device_module (cluster_id);
