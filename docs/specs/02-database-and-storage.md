# Database & Vector Storage Specification

## 1. Engine & Extensions

- **DBMS**: PostgreSQL 17 (`pgvector/pgvector:pg17`).
- **Extensions**:
  - `vector` (`pgvector`) for dense float32 vector storage and HNSW approximate nearest-neighbor indexing.
  - `pgcrypto` (or built-in `gen_random_uuid()`) for UUID primary keys.
- **Schema Management**: Managed exclusively by **Flyway** inside `HubService` (`src/main/resources/db/migration/V{N}__{description}.sql`). Hibernate runs with `spring.jpa.hibernate.ddl-auto=validate` so the JPA mapping is continuously verified against Flyway migrations.

---

## 2. Relational & Vector Schema

```mermaid
erDiagram
    profile ||--o{ profile_measurement : "records"
    profile ||--o{ profile_embedding : "identifies_via"

    profile {
        uuid id PK "default gen_random_uuid()"
        varchar_100 name "NOT NULL"
        timestamptz created_at "NOT NULL default now()"
        timestamptz updated_at "NOT NULL default now()"
    }

    profile_measurement {
        uuid id PK "default gen_random_uuid()"
        uuid profile_id FK "NOT NULL ON DELETE CASCADE"
        decimal_5_2 weight_value "NOT NULL CHECK (weight_value > 0)"
        varchar_64 source_device_id "NULLABLE"
        real match_distance "NULLABLE"
        timestamptz measured_at "NOT NULL"
        timestamptz recorded_at "NOT NULL default now()"
    }

    profile_embedding {
        uuid id PK "default gen_random_uuid()"
        uuid profile_id FK "NOT NULL ON DELETE CASCADE"
        vector_512 embedding "NOT NULL"
        varchar_64 model_version "NOT NULL"
        real detection_confidence "NULLABLE"
        timestamptz created_at "NOT NULL default now()"
    }
```

---

## 3. Table & Constraint Definitions

### 3.1 `profile`
| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PRIMARY KEY DEFAULT gen_random_uuid()` | Surrogate identifier |
| `name` | `VARCHAR(100)` | `NOT NULL CHECK (char_length(trim(name)) > 0)` | Display name |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Creation UTC timestamp |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Last update UTC timestamp |

### 3.2 `profile_measurement`
| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PRIMARY KEY DEFAULT gen_random_uuid()` | Surrogate identifier |
| `profile_id` | `UUID` | `NOT NULL REFERENCES profile(id) ON DELETE CASCADE` | Owner profile |
| `weight_value` | `DECIMAL(5, 2)` | `NOT NULL CHECK (weight_value > 0)` | Weight in **kilograms (`kg`)**, `0.01–999.99` |
| `source_device_id` | `VARCHAR(64)` | `NULL` | Originating device (`sim-webcam-01`, `esp32-scale-01`, or `manual`) |
| `match_distance` | `REAL` | `NULL CHECK (match_distance >= 0 AND match_distance <= 2)` | Cosine distance of the biometric match (`NULL` for manual entries) |
| `measured_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC timestamp captured at the scale / input source |
| `recorded_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | UTC timestamp when persisted by `HubService` |

### 3.3 `profile_embedding`
| Column | Type | Constraints | Notes |
|---|---|---|---|
| `id` | `UUID` | `PRIMARY KEY DEFAULT gen_random_uuid()` | Surrogate identifier |
| `profile_id` | `UUID` | `NOT NULL REFERENCES profile(id) ON DELETE CASCADE` | Owner profile (1:N multiple angles/lighting conditions) |
| `embedding` | `VECTOR(512)` | `NOT NULL` | L2-normalized 512-dim `float32` feature vector |
| `model_version` | `VARCHAR(64)` | `NOT NULL` | Model provenance tag (e.g., `buffalo_s:w600k_mbf:v1`) |
| `detection_confidence` | `REAL` | `NULL` | Face detector score (`0.0–1.0`) at enrollment |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Enrollment UTC timestamp |

---

## 4. Indexing Strategy

```sql
-- Fast chronological measurement queries per profile
CREATE INDEX idx_profile_measurement_profile_measured
    ON profile_measurement (profile_id, measured_at DESC);

-- Fast embedding lookups and cascade operations per profile
CREATE INDEX idx_profile_embedding_profile_id
    ON profile_embedding (profile_id);

-- Fast filtering by model version during vector matching
CREATE INDEX idx_profile_embedding_model_version
    ON profile_embedding (model_version);

-- HNSW Approximate Nearest Neighbor index using Cosine Distance
CREATE INDEX idx_profile_embedding_hnsw_cosine
    ON profile_embedding
    USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);
```

---

## 5. Vector Similarity Search Semantics

### 5.1 Distance Metric & Thresholding
- Embeddings are L2-normalized (`||v||_2 = 1.0`).
- `pgvector`'s cosine distance operator `<=>` returns `1 - cosine_similarity`, ranging in `[0.0, 2.0]` (`0.0` = identical vectors, `1.0` = orthogonal).
- Queries **MUST** filter by `model_version` so embeddings from different model families are never compared in the same vector space.
- Queries **MUST** apply an upper distance bound (`embedding <=> :queryVector <= :maxDistance`) configured via `app.biometrics.max-cosine-distance` (default **`0.45`**, corresponding to cosine similarity ≥ `0.55`).

### 5.2 Canonical Lookup Query
```sql
SELECT
    pe.profile_id,
    p.name AS profile_name,
    (pe.embedding <=> CAST(:queryVector AS vector)) AS cosine_distance
FROM profile_embedding pe
JOIN profile p ON p.id = pe.profile_id
WHERE pe.model_version = :modelVersion
  AND (pe.embedding <=> CAST(:queryVector AS vector)) <= :maxDistance
ORDER BY cosine_distance ASC
LIMIT 1;
```

- When multiple embeddings exist per profile (e.g., 3–5 enrollment photos across lighting/angles), the closest single embedding across all profiles wins provided its distance is within `maxDistance`.
- If no row satisfies the threshold, the service returns no match and emits a `NO_PROFILE_MATCH` event rather than assigning the measurement to an arbitrary nearest neighbor.

---

## 6. Seed & Test Data Standards

- Production and default migrations (`V1__initial_schema.sql`, etc.) create schema objects only—no hardcoded demo profiles.
- Optional development seed data lives in a dedicated dev-only migration location (`db/seed` activated only under `spring.profiles.active=dev`) with valid 512-dim normalized vectors and realistic UTC timestamps.
- Automated integration tests run against ephemeral `pgvector/pgvector:pg17` Testcontainers executing the exact Flyway migrations.
