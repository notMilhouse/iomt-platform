# IoMT Generalization, Modules/Clusters & Pluggable Storage Specification

## 1. Architectural Vision

This specification defines Phase 5.3–5.5: evolving the platform from a single-home smart scale into a composable, multi-sensor **Internet of Medical Things (IoMT)** platform suitable for homes, clinics, hospitals, or industrial environments while preserving backward compatibility with `smartscale/v1`.

Core abstractions:
1. **Module**: An individual edge device (ESP32-S3 kit or virtual simulator) composed of pluggable **Identity Modalities** and **Sensor Drivers**.
2. **Cluster**: A logical group of Modules co-located at a station, room, ward, or facility zone (a smart home is simply a 1-cluster deployment).
3. **Storage Independence**: Hexagonal persistence ports allow keeping PostgreSQL + `pgvector` for relational/vector workloads while optionally plugging in high-throughput time-series backends (e.g., Apache Cassandra / ScyllaDB) at multi-cluster scale.

---

## 2. Device Registry & Live Fleet Presence (`V3__device_registry.sql`)

```sql
CREATE TABLE cluster (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    slug        VARCHAR(64) NOT NULL UNIQUE,
    name        VARCHAR(100) NOT NULL,
    location    VARCHAR(200),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE device_module (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    cluster_id        UUID NOT NULL REFERENCES cluster(id) ON DELETE CASCADE,
    device_id         VARCHAR(64) NOT NULL UNIQUE,
    display_name      VARCHAR(100) NOT NULL,
    device_type       VARCHAR(32) NOT NULL,       -- 'esp32s3' | 'simulator'
    capabilities_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    firmware_version  VARCHAR(64),
    status            VARCHAR(16) NOT NULL DEFAULT 'offline', -- 'online' | 'offline'
    last_seen_at      TIMESTAMPTZ,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
```

- `HubService` subscribes to `smartscale/v1/devices/+/status` (and `iomt/v1/clusters/+/modules/+/status`) to upsert `status` and `last_seen_at` automatically from MQTT birth and LWT messages.
- REST endpoints: `GET /api/devices`, `GET /api/devices/{deviceId}`, `PUT /api/devices/{deviceId}` (rename / assign cluster).
- Dashboard **Devices** view renders live online/offline indicators, firmware versions, capabilities, and last heartbeat timestamps.

---

## 3. Unassigned Measurement Review Queue (`V4__unassigned_measurements.sql`)

When an edge weigh-in exhausts its retry budget (`NO_PROFILE_MATCH`), the measurement can optionally be queued for manual claiming without storing raw biometric images:

```sql
CREATE TABLE unassigned_measurement (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    device_id         VARCHAR(64) NOT NULL,
    weight_value      DECIMAL(5, 2) NOT NULL CHECK (weight_value > 0),
    best_distance     REAL,
    candidate_profile UUID REFERENCES profile(id) ON DELETE SET NULL,
    measured_at       TIMESTAMPTZ NOT NULL,
    recorded_at       TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at        TIMESTAMPTZ NOT NULL DEFAULT (CURRENT_TIMESTAMP + INTERVAL '7 days')
);
```

- **Endpoints**:
  - `GET /api/measurements/unassigned` — lists pending readings (newest first).
  - `POST /api/measurements/unassigned/{id}/claim` (`{ profileId }`) — atomically inserts into `profile_measurement` (`source_device_id = device_id`) and deletes from `unassigned_measurement`.
  - `DELETE /api/measurements/unassigned/{id}` — discards reading.
- **Retention**: Scheduled job purges expired unclaimed entries automatically.

---

## 4. Sensor & Identity Modality Abstraction (`V5__iomt_metrics.sql`)

### 4.1 Pluggable Identity Assertions
Instead of assuming every station uses a camera, biometric/identity matching is modeled through a modality strategy port (`IdentityResolverPort`):

| Modality | Payload Type | Matching Strategy |
|---|---|---|
| `face_embedding` | `float[512]` + `modelVersion` | `pgvector` HNSW cosine distance `<= threshold` |
| `fingerprint_template` | `float[N]` or template hash | Vector similarity or sensor-verified template ID |
| `rfid_badge` | `uid` (hex string) | Exact lookup in `profile_credential` table |
| `manual_pin` | `profileId` + PIN hash | Direct profile verification |

### 4.2 Generalized Health Telemetry (`health_metric`)
```sql
CREATE TABLE health_metric (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    profile_id       UUID NOT NULL REFERENCES profile(id) ON DELETE CASCADE,
    cluster_id       UUID REFERENCES cluster(id) ON DELETE SET NULL,
    source_device_id VARCHAR(64),
    metric_type      VARCHAR(48) NOT NULL,   -- WEIGHT_KG, BMI, BODY_FAT_PCT, BP_SYS_MMHG, BP_DIA_MMHG, GLUCOSE_MG_DL, SPO2_PCT, TEMP_C
    metric_value     DOUBLE PRECISION NOT NULL,
    unit             VARCHAR(24) NOT NULL,
    match_modality   VARCHAR(32),
    match_confidence REAL,
    metadata_json    JSONB NOT NULL DEFAULT '{}'::jsonb,
    measured_at      TIMESTAMPTZ NOT NULL,
    recorded_at      TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_health_metric_profile_type_time
    ON health_metric (profile_id, metric_type, measured_at DESC);
```
- Existing `/api/measurements` endpoints remain 100% backward-compatible for `WEIGHT_KG`.
- New `/api/metrics` endpoints support querying and charting any `metric_type` per profile or cluster.

### 4.3 Cluster-Aware MQTT Protocol (`iomt/v1`)
```text
iomt/v1/clusters/{clusterId}/modules/{moduleId}/telemetry/unprofiled
iomt/v1/clusters/{clusterId}/modules/{moduleId}/telemetry/profiled
iomt/v1/clusters/{clusterId}/modules/{moduleId}/telemetry/failed
iomt/v1/clusters/{clusterId}/modules/{moduleId}/status
```

Example `telemetry/unprofiled` envelope:
```json
{
  "schemaVersion": "2.0",
  "correlationId": "8f14e45f-ea6e-4c9b-9a2e-7b2f6c1e2a10",
  "clusterId": "home-main",
  "moduleId": "esp32s3-scale-01",
  "attempt": 1,
  "measuredAt": "2026-11-28T20:15:30.120Z",
  "identity": {
    "modality": "face_embedding",
    "modelVersion": "espdl:mfn_s8:v1",
    "vector": [0.012, -0.045, "..."]
  },
  "metrics": [
    { "type": "WEIGHT_KG", "value": 78.65, "unit": "kg" }
  ]
}
```
`HubService` supports both `smartscale/v1` and `iomt/v1` adapters concurrently during transition.

---

## 5. Dynamic Module Manifest & Interactive Firmware Builder

To configure and build heterogeneous ESP32 modules without hand-editing C code:

```yaml
# Example: prod/edge/manifests/home-scale-01.yaml
clusterId: home-main
moduleId: esp32s3-scale-01
targetBoard: esp32s3_freenove_cam
transport:
  protocol: mqtt5
  tls: true
  brokerUri: mqtts://192.168.1.50:8883
identity:
  modality: face_embedding
  engine: esp_dl_mobilefacenet
  cameraPinout: freenove_esp32s3_wroom
sensors:
  - driver: hx711_scale
    doutGpio: 1
    sckGpio: 2
    stabilizationToleranceKg: 0.05
    stabilizationSamples: 10
```

An interactive CLI tool (`edge-builder`) reads or prompts for a manifest and:
1. Generates `sdkconfig.defaults` and `module_config.h` enabling only the selected ESP-IDF components.
2. Runs `idf.py set-target esp32s3 && idf.py build` cleanly.
3. Flashes the device (`idf.py flash`) and provisions Wi-Fi/MQTT credentials into NVS (`nvs_partition_gen.py`) without embedding secrets in firmware source code.

---

## 6. Pluggable High-Throughput Storage (Cassandra / ScyllaDB Path)

At single-household or small-clinic scale, PostgreSQL + `pgvector` handles both transactional data and time-series metrics cleanly. For high-write multi-cluster deployments (hospitals, factories, continuous telemetry):

- **Hexagonal Separation**: Because `HubService` isolates persistence behind `MeasurementRepository` / `HealthMetricRepository`, time-series storage can be swapped via Spring profile (`app.storage.timeseries=postgres|cassandra`) without modifying domain services or MQTT orchestration.
- **Target Cassandra Data Model** (query-first partitioning):
  ```cql
  CREATE TABLE health_metrics_by_profile_month (
      cluster_id       text,
      profile_id       uuid,
      year_month       text,         -- e.g., '2026-11' (bounds partition size)
      metric_type      text,
      measured_at      timestamp,
      measurement_id   uuid,
      source_device_id text,
      metric_value     double,
      unit             text,
      match_confidence float,
      PRIMARY KEY ((cluster_id, profile_id, year_month), metric_type, measured_at, measurement_id)
  ) WITH CLUSTERING ORDER BY (metric_type ASC, measured_at DESC, measurement_id DESC);
  ```
- **Polyglot Persistence Split**: Keep relational profiles, auth, clusters, and HNSW biometric vectors in PostgreSQL/`pgvector` (or a dedicated vector DB), and route append-heavy multi-cluster telemetry writes to Cassandra/ScyllaDB.

---

## 7. Observability Metrics (`/actuator/prometheus`)

Expose Micrometer counters and timers in `HubService`:
- `smartscale_weighin_total{outcome="profiled|failed", device_id, reason}`
- `smartscale_weighin_latency_seconds` (`recorded_at - measured_at`)
- `smartscale_vector_search_duration_seconds`
- `smartscale_inference_extract_duration_seconds{status}`
- `smartscale_active_sse_subscribers`
