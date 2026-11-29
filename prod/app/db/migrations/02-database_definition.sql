-- Database schema definition for Smart Scale PoC (profile_measurements)

CREATE EXTENSION IF NOT EXISTS vector;

-- table: profile
-- stores registered user profiles
CREATE TABLE profile (
    id   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name varchar(100) NOT NULL
);

-- table: profile_measurement
-- stores weight measurements associated with a profile
CREATE TABLE profile_measurement (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    profile_id   uuid          NOT NULL,
    weight_value decimal(5, 2) NOT NULL CHECK (weight_value > 0),
    measured_at  timestamptz DEFAULT current_timestamp,
    recorded_at  timestamptz DEFAULT current_timestamp,

    CONSTRAINT fk_profile_measurement_profile_id
        FOREIGN KEY (profile_id) REFERENCES profile (id)
            ON DELETE CASCADE
);

-- table: profile_embedding
-- stores 512-dimensional L2-normalized facial embeddings for biometric matching
CREATE TABLE profile_embedding (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    profile_id uuid        NOT NULL,
    embedding  vector(512) NOT NULL,

    CONSTRAINT fk_profile_embedding_profile_id
        FOREIGN KEY (profile_id) REFERENCES profile (id)
            ON DELETE CASCADE
);

-- indexes for query and vector similarity search performance
CREATE INDEX idx_profile_measurement_profile_id
    ON profile_measurement (profile_id, measured_at DESC);

CREATE INDEX idx_profile_embedding_profile_id
    ON profile_embedding (profile_id);

CREATE INDEX idx_profile_embedding_cosine_ops
    ON profile_embedding
    USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);
