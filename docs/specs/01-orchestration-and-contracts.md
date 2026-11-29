# Inter-Layer Orchestration & Contracts Specification

## 1. Core End-to-End Workflows

### 1.1 Profile Creation & Face Enrollment

Users enroll one or more reference face photographs via the Web Dashboard. `HubService` coordinates with the Face Inference Service in memory and persists only the extracted 512-dimensional vector.

```mermaid
sequenceDiagram
    actor User
    participant Web as Web Dashboard
    participant Hub as HubService (API)
    participant Inf as Face Inference Service
    participant DB as PostgreSQL + pgvector

    User->>Web: Create profile (name) + select/capture photos
    Web->>Hub: POST /api/profiles { name }
    Hub->>DB: INSERT INTO profile
    DB-->>Hub: Profile (UUID)
    Hub-->>Web: 201 Created { id, name }

    loop For each selected photo
        Web->>Hub: POST /api/profiles/{id}/embeddings (multipart: file)
        Hub->>Inf: POST /v1/embeddings/extract (multipart: file)
        Note over Inf: Detect face (SCRFD) -> Align -> MobileFaceNet -> L2 norm<br/>Discard image from memory
        alt Exactly 1 valid face detected
            Inf-->>Hub: 200 OK { embedding[512], modelVersion, confidence }
            Hub->>DB: INSERT INTO profile_embedding
            DB-->>Hub: Embedding (UUID)
            Hub-->>Web: 201 Created { id, profileId, modelVersion, createdAt }
        else No face or multiple faces
            Inf-->>Hub: 422 Unprocessable Entity { code, detail }
            Hub-->>Web: 422 Unprocessable Entity (RFC 7807 ProblemDetail)
        end
    end
```

### 1.2 Weigh-In Identification — Match Found

```mermaid
sequenceDiagram
    participant Edge as Edge Client (Simulator / ESP32-S3)
    participant MQTT as Mosquitto Broker
    participant Hub as HubService (MQTT Adapter)
    participant DB as PostgreSQL + pgvector
    participant Web as Web Dashboard (SSE)

    Note over Edge: 1. Acquire stabilized weight (kg)<br/>2. Capture face frame & extract 512-d embedding
    Edge->>MQTT: PUBLISH smartscale/v1/devices/{deviceId}/measurements/unprofiled
    MQTT->>Hub: Deliver message (QoS 1)
    Hub->>DB: Nearest-neighbor cosine search (distance <= threshold)
    DB-->>Hub: Match { profileId, profileName, cosineDistance }
    Hub->>DB: INSERT INTO profile_measurement
    DB-->>Hub: Saved Measurement
    Hub->>MQTT: PUBLISH smartscale/v1/devices/{deviceId}/measurements/profiled
    MQTT->>Edge: Deliver ack (QoS 1)
    Hub-->>Web: SSE event: measurement.recorded
```

### 1.3 Weigh-In Identification — Unmatched & Retry Flow

```mermaid
sequenceDiagram
    participant Edge as Edge Client (Simulator / ESP32-S3)
    participant MQTT as Mosquitto Broker
    participant Hub as HubService (MQTT Adapter)
    participant DB as PostgreSQL + pgvector

    Edge->>MQTT: PUBLISH .../measurements/unprofiled (attempt = 1)
    MQTT->>Hub: Deliver message
    Hub->>DB: Cosine search (best distance > threshold)
    DB-->>Hub: No match within threshold
    Hub->>MQTT: PUBLISH .../measurements/failed { correlationId, reason: "NO_PROFILE_MATCH", retryAllowed: true }
    MQTT->>Edge: Deliver failure event
    Note over Edge: If attempt < maxRetries (3):<br/>re-capture face frame & re-publish with incremented attempt.<br/>Otherwise return to IDLE and notify user locally.
```

---

## 2. MQTT Event Contract (`smartscale/v1`)

- **Protocol**: MQTT v5.0 (compatible with MQTT v3.1.1 payloads; JSON UTF-8 bodies).
- **Topic Namespace**: `smartscale/v1/devices/{deviceId}/...`
- **Authentication**: Username/password required; ACLs restrict edge devices to their own `{deviceId}` subtree and grant `hub-service` wildcard read/write on `smartscale/v1/devices/+/measurements/#` and read on `smartscale/v1/devices/+/status`.

### 2.1 Topic Catalog

| Topic | Direction | QoS | Retain | Purpose |
|---|---|---|---|---|
| `smartscale/v1/devices/{deviceId}/measurements/unprofiled` | Edge → Hub | `1` | `false` | Stabilized weight + 512-d face embedding submitted for identification. |
| `smartscale/v1/devices/{deviceId}/measurements/profiled` | Hub → Edge | `1` | `false` | Confirmation that a profile was matched and measurement persisted. |
| `smartscale/v1/devices/{deviceId}/measurements/failed` | Hub → Edge | `1` | `false` | Notification that identification or validation failed, signaling retry eligibility. |
| `smartscale/v1/devices/{deviceId}/status` | Edge → Broker | `1` | `true` | Online heartbeat and Last Will & Testament (`online` / `offline`). |

### 2.2 Payload Schemas

#### `measurements/unprofiled` (Edge → Hub)
```json
{
  "schemaVersion": "1.0",
  "correlationId": "8f14e45f-ea6e-4c9b-9a2e-7b2f6c1e2a10",
  "deviceId": "sim-webcam-01",
  "attempt": 1,
  "weightKg": 78.65,
  "measuredAt": "2026-11-28T20:15:30.120Z",
  "modelVersion": "buffalo_s:w600k_mbf:v1",
  "embedding": [0.0123, -0.0451, "... 512 float32 values (L2-normalized)"]
}
```

#### `measurements/profiled` (Hub → Edge)
```json
{
  "schemaVersion": "1.0",
  "correlationId": "8f14e45f-ea6e-4c9b-9a2e-7b2f6c1e2a10",
  "deviceId": "sim-webcam-01",
  "measurementId": "c3d4e5f6-1111-4222-8333-444455556666",
  "profileId": "a1b2c3d4-0000-4000-8000-000000000001",
  "profileName": "Gabriel",
  "weightKg": 78.65,
  "cosineDistance": 0.241,
  "recordedAt": "2026-11-28T20:15:30.310Z"
}
```

#### `measurements/failed` (Hub → Edge)
```json
{
  "schemaVersion": "1.0",
  "correlationId": "8f14e45f-ea6e-4c9b-9a2e-7b2f6c1e2a10",
  "deviceId": "sim-webcam-01",
  "reason": "NO_PROFILE_MATCH",
  "message": "No enrolled profile matched within cosine distance threshold 0.45",
  "bestDistance": 0.612,
  "retryAllowed": true,
  "timestamp": "2026-11-28T20:15:30.280Z"
}
```
Reason codes: `NO_PROFILE_MATCH`, `MODEL_VERSION_MISMATCH`, `INVALID_PAYLOAD`, `INTERNAL_ERROR`. `retryAllowed` is `true` only for `NO_PROFILE_MATCH` and transient `INTERNAL_ERROR`.

#### `status` (Edge LWT & Birth)
```json
{
  "deviceId": "sim-webcam-01",
  "deviceType": "simulator",
  "status": "online",
  "timestamp": "2026-11-28T20:00:00Z"
}
```

---

## 3. REST & SSE Contract Summary (`HubService`)

Base URL: `/api`

| Method & Path | Description | Request | Response |
|---|---|---|---|
| `POST /api/profiles` | Create profile | `{ "name": "Gabriel" }` | `201 Created` `ProfileResponse` |
| `GET /api/profiles` | List profiles (with embedding & measurement counts) | — | `200 OK` `ProfileResponse[]` |
| `GET /api/profiles/{id}` | Get profile by ID | — | `200 OK` `ProfileResponse` |
| `PUT /api/profiles/{id}` | Update profile name | `{ "name": "Gabriel S." }` | `200 OK` `ProfileResponse` |
| `DELETE /api/profiles/{id}` | Delete profile & cascaded data | — | `204 No Content` |
| `POST /api/profiles/{profileId}/embeddings` | Upload face photo & store extracted embedding | `multipart/form-data` (`file`) | `201 Created` `EmbeddingResponse` |
| `GET /api/profiles/{profileId}/embeddings` | List embeddings for a profile | — | `200 OK` `EmbeddingResponse[]` |
| `POST /api/embeddings/search` | Search matching profile by 512-d vector | `{ "embedding": float[512], "modelVersion": "..." }` | `200 OK` `EmbeddingMatchResponse` / `404` |
| `DELETE /api/embeddings/{id}` | Delete a single embedding | — | `204 No Content` |
| `POST /api/measurements` | Manually record a weight measurement | `{ "profileId", "weightKg", "measuredAt" }` | `201 Created` `MeasurementResponse` |
| `GET /api/measurements` | List measurements (optional `profileId`, `from`, `to`, pagination) | Query params | `200 OK` `Page<MeasurementResponse>` |
| `GET /api/measurements/by-profile/{profileId}` | List measurements for profile sorted by `measuredAt DESC` | Optional `from`, `to` | `200 OK` `MeasurementResponse[]` |
| `DELETE /api/measurements/{id}` | Delete measurement | — | `204 No Content` |
| `GET /api/events/stream` | Server-Sent Events stream for live dashboard updates | `Accept: text/event-stream` | `measurement.recorded`, `measurement.failed` |
| `GET /actuator/health` | Service & dependency health | — | `200 OK` |

All error responses conform to **RFC 7807 (`application/problem+json`)**.

---

## 4. Internal Inference Contract (`Face Inference Service`)

Base URL: `http://face-inference:8000` (internal Docker network)

| Method & Path | Request | Response |
|---|---|---|
| `POST /v1/embeddings/extract` | `multipart/form-data` with `file` (JPEG/PNG/WebP, max 10 MB) | `200 OK`: `{ "embedding": float[512], "dimension": 512, "modelVersion": "buffalo_s:w600k_mbf:v1", "detectionConfidence": 0.94, "processingTimeMs": 68 }` |
| `GET /health` | — | `200 OK`: `{ "status": "ok", "modelVersion": "buffalo_s:w600k_mbf:v1", "dimension": 512, "ready": true }` |

---

## 5. Unified Docker Compose Orchestration

A single root `docker-compose.yml` orchestrates the entire local software stack on a shared user-defined bridge network (`smart_scale_net`):

| Service | Image / Build | Internal Address | Host Port (Dev) | Depends On (Healthy) |
|---|---|---|---|---|
| `postgres` | `pgvector/pgvector:pg17` | `postgres:5432` | `5432` (bind `127.0.0.1`) | — |
| `mosquitto` | `eclipse-mosquitto:2.0` | `mosquitto:1883` | `1883` | — |
| `face-inference` | `./prod/app/inference` | `face-inference:8000` | `8000` (bind `127.0.0.1`) | — |
| `hub-service` | `./prod/app/api` | `hub-service:8080` | `8080` | `postgres`, `mosquitto`, `face-inference` |
| `web-dashboard` | `./prod/app/web/weight-tracker-dashboard` | `web-dashboard:80` | `3000` | `hub-service` |

- Optional dev profile (`--profile tools`) starts `pgadmin` on `127.0.0.1:8081` with standard login authentication enabled.
- Every service defines a `healthcheck` and pulls secrets/config from `.env` (gitignored, documented via `.env.example`).
- The Python Webcam Edge Client runs natively on the host OS (for direct webcam access) and connects to `mqtt://localhost:1883` with its device MQTT credentials.
