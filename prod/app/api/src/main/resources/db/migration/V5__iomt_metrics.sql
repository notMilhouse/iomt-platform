-- Generalized multi-metric IoMT telemetry records

CREATE TABLE health_metric (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    profile_id UUID NOT NULL REFERENCES profile (id) ON DELETE CASCADE,
    cluster_id UUID REFERENCES cluster (id) ON DELETE SET NULL,
    source_device_id VARCHAR(64),
    metric_type VARCHAR(48) NOT NULL,
    metric_value DOUBLE PRECISION NOT NULL,
    unit VARCHAR(24) NOT NULL,
    match_modality VARCHAR(32),
    match_confidence REAL,
    metadata_json TEXT NOT NULL DEFAULT '{}',
    measured_at TIMESTAMPTZ NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_health_metric_profile_type_time
    ON health_metric (profile_id, metric_type, measured_at DESC);
