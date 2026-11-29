-- Initial relational and vector schema for Smart Scale HubService

CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE profile (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(100) NOT NULL CHECK (char_length(trim(name)) > 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE profile_measurement (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    profile_id UUID NOT NULL REFERENCES profile (id) ON DELETE CASCADE,
    weight_value DECIMAL(5, 2) NOT NULL CHECK (weight_value > 0),
    source_device_id VARCHAR(64) NULL,
    match_distance REAL NULL CHECK (match_distance >= 0 AND match_distance <= 2),
    measured_at TIMESTAMPTZ NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE profile_embedding (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    profile_id UUID NOT NULL REFERENCES profile (id) ON DELETE CASCADE,
    embedding VECTOR(512) NOT NULL,
    model_version VARCHAR(64) NOT NULL,
    detection_confidence REAL NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_profile_measurement_profile_measured
    ON profile_measurement (profile_id, measured_at DESC);

CREATE INDEX idx_profile_embedding_profile_id
    ON profile_embedding (profile_id);

CREATE INDEX idx_profile_embedding_model_version
    ON profile_embedding (model_version);

CREATE INDEX idx_profile_embedding_hnsw_cosine
    ON profile_embedding
    USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);
