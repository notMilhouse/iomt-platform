-- Queue for unmatched edge weigh-ins awaiting manual household review

CREATE TABLE unassigned_measurement (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    household_id UUID NOT NULL REFERENCES household (id) ON DELETE CASCADE,
    device_id VARCHAR(64) NOT NULL,
    weight_value DECIMAL(5, 2) NOT NULL CHECK (weight_value > 0),
    best_distance REAL,
    candidate_profile_id UUID REFERENCES profile (id) ON DELETE SET NULL,
    measured_at TIMESTAMPTZ NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL DEFAULT (now() + INTERVAL '7 days')
);

CREATE INDEX idx_unassigned_measurement_household_measured
    ON unassigned_measurement (household_id, measured_at DESC);
