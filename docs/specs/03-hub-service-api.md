# HubService (Backend API & Event Hub) Specification

## 1. Technology Stack

- **Language & Runtime**: Kotlin 2.1+ on JVM 21 (aligned across `kotlin("jvm")`, `kotlin("plugin.spring")`, and `kotlin("plugin.jpa")`).
- **Framework**: Spring Boot 3.5.x (`spring-boot-starter-web`, `spring-boot-starter-data-jpa`, `spring-boot-starter-validation`, `spring-boot-starter-actuator`, `spring-boot-starter-integration`, `spring-integration-mqtt`).
- **Persistence**: PostgreSQL JDBC driver, Flyway (`flyway-core`, `flyway-database-postgresql`), and Hibernate Vector (`org.hibernate.orm:hibernate-vector`, version aligned to Spring Boot's Hibernate BOM).
- **API Documentation**: `springdoc-openapi-starter-webmvc-ui` (`/swagger-ui.html`, `/v3/api-docs`).
- **Testing**: JUnit 5, MockK, Spring Boot Test, and Testcontainers (`pgvector/pgvector:pg17` and `eclipse-mosquitto:2.0`).

---

## 2. Hexagonal Architecture Layout

Package root: `org.tcc.api`

```text
org.tcc.api
├── ApiApplication.kt
├── domain/                          # Pure Kotlin models, invariants & port interfaces (no Spring/JPA)
│   ├── profile/
│   │   ├── Profile.kt
│   │   └── ProfileRepository.kt
│   ├── measurement/
│   │   ├── Measurement.kt
│   │   └── MeasurementRepository.kt
│   ├── embedding/
│   │   ├── Embedding.kt
│   │   ├── EmbeddingMatch.kt
│   │   ├── EmbeddingExtractorPort.kt
│   │   └── EmbeddingRepository.kt
│   └── event/
│       ├── WeighInEvent.kt
│       └── EventPublisherPort.kt
├── application/                     # Use-case services & DTOs (@Service, @Transactional)
│   ├── profile/
│   ├── measurement/
│   ├── embedding/
│   └── weighin/
│       └── WeighInOrchestrationService.kt
└── infrastructure/                  # Inbound & outbound adapters + configuration
    ├── api/                         # REST controllers, GlobalExceptionHandler, SseController
    ├── mqtt/                        # Spring Integration MQTT inbound/outbound flows
    ├── inference/                   # RestClient adapter calling Face Inference Service
    ├── persistence/
    │   ├── entity/                  # JPA entities (@Entity, SqlTypes.VECTOR -> FloatArray)
    │   ├── jpa/                     # Spring Data JpaRepository + native pgvector queries
    │   └── adapter/                 # Domain Repository implementations
    └── config/                      # CorsConfig, MqttConfig, InferenceClientConfig, OpenApiConfig
```

---

## 3. Domain Models & Invariants

### 3.1 `Profile`
- `id: UUID` (generated on creation via `UUID.randomUUID()` or DB default on insert, never null after persistence).
- `name: String` — trimmed, non-blank, `1..100` characters (enforced in domain `init` block and `rename()`).
- `createdAt: Instant`, `updatedAt: Instant`.

### 3.2 `Measurement`
- `id: UUID`
- `profileId: UUID`
- `weightKg: BigDecimal` — strictly `> 0.00` and `<= 999.99`, scaled to 2 decimal places (`RoundingMode.HALF_UP`).
- `sourceDeviceId: String?` (e.g., `sim-webcam-01`, `esp32-scale-01`, `manual`).
- `matchDistance: Float?` (nullable for manual entries; in `[0.0, 2.0]` for biometric matches).
- `measuredAt: Instant`
- `recordedAt: Instant`

### 3.3 `Embedding` & `EmbeddingMatch`
- `Embedding(id: UUID, profileId: UUID, featureVector: FloatArray, modelVersion: String, detectionConfidence: Float?, createdAt: Instant)`:
  - Enforces `featureVector.size == expectedDimension` (`512`) and finite non-zero norm.
  - Implements array-safe `equals` and `hashCode` (`contentEquals` / `contentHashCode`).
- `EmbeddingMatch(profileId: UUID, profileName: String, cosineDistance: Float)`.

---

## 4. Application Services & Use Cases

### 4.1 `ProfileService`
- `createProfile(name)` → validates & persists profile.
- `getProfile(id)` / `listProfiles()` → returns `ProfileResponse(id, name, embeddingCount, measurementCount, createdAt, updatedAt)`.
- `updateProfile(id, name)` → validates & updates name and `updatedAt`.
- `deleteProfile(id)` → verifies existence (throws `ResourceNotFoundException` → `404`), cascades removal of measurements and embeddings.

### 4.2 `EmbeddingService`
- `enrollFromImage(profileId, file)`:
  1. Verifies profile exists (`404` if absent).
  2. Validates multipart upload (non-empty, `<= 10 MB`, allowed MIME types: `image/jpeg`, `image/png`, `image/webp`).
  3. Calls `EmbeddingExtractorPort.extract(bytes, filename, contentType)` (HTTP adapter to Face Inference Service).
  4. Persists `Embedding` with returned `FloatArray`, `modelVersion`, and `detectionConfidence`.
  5. Returns `EmbeddingResponse(id, profileId, modelVersion, detectionConfidence, createdAt)` (raw vector omitted from standard list/create responses to keep payloads compact).
- `listByProfile(profileId)` → verifies profile exists (`404`), returns enrolled embeddings metadata.
- `searchByVector(featureVector, modelVersion, maxDistance)` → executes `pgvector` cosine distance query; returns `EmbeddingMatch?`.
- `deleteEmbedding(id)` → deletes single embedding (`404` if not found).

### 4.3 `MeasurementService`
- `createManualMeasurement(profileId, weightKg, measuredAt)` → verifies profile exists (`404`), persists with `sourceDeviceId = "manual"`.
- `listByProfile(profileId, from?, to?)` → returns measurements ordered by `measuredAt DESC`.
- `listAll(profileId?, from?, to?, pageable)` → paginated query (`Page<MeasurementResponse>`).
- `deleteMeasurement(id)` → deletes measurement (`404` if not found).

### 4.4 `WeighInOrchestrationService`
Handles incoming `UnprofiledWeighInEvent` from the MQTT inbound adapter:
1. Validates payload (`weightKg > 0`, vector dimension == `512`, `modelVersion` matches configured active model). On validation error, publishes `measurements/failed` with `INVALID_PAYLOAD` or `MODEL_VERSION_MISMATCH` (`retryAllowed = false`).
2. Queries `EmbeddingRepository.findClosestMatch(embedding, modelVersion, maxCosineDistance)`.
3. **If matched**:
   - Persists `Measurement` with `sourceDeviceId = deviceId` and `matchDistance = match.cosineDistance`.
   - Publishes `measurements/profiled` to `smartscale/v1/devices/{deviceId}/measurements/profiled`.
   - Emits `measurement.recorded` to connected SSE dashboard subscribers.
4. **If unmatched**:
   - Publishes `measurements/failed` with `reason = NO_PROFILE_MATCH`, `bestDistance`, `retryAllowed = true`.
   - Emits `measurement.failed` to connected SSE subscribers (for optional UI visibility).

---

## 5. Inbound & Outbound Adapters

### 5.1 REST API & Error Handling
- Global `@RestControllerAdvice` translating exceptions into **RFC 7807 `ProblemDetail`** JSON responses:
  - `MethodArgumentNotValidException` / `IllegalArgumentException` → `400 Bad Request` (field errors map).
  - `ResourceNotFoundException` → `404 Not Found`.
  - `FaceExtractionException` (`NO_FACE_DETECTED`, `MULTIPLE_FACES_DETECTED`, `LOW_QUALITY_FACE`) → `422 Unprocessable Entity` with machine-readable `errorCode`.
  - `InferenceServiceUnavailableException` → `503 Service Unavailable`.
- No controller-level wildcard `@CrossOrigin`; CORS is governed centrally by `org.tcc.api.infrastructure.config.CorsConfig` reading `app.cors.allowed-origins`.

### 5.2 Server-Sent Events (SSE)
- `GET /api/events/stream` registers an `SseEmitter` (with periodic `: heartbeat` comments every 30s and automatic cleanup on completion/timeout/error).
- Broadcasts lightweight JSON payloads on `measurement.recorded` so open dashboard tabs update immediately when a weigh-in completes.

### 5.3 MQTT Adapter (Spring Integration)
- Subscribes to `smartscale/v1/devices/+/measurements/unprofiled` (QoS 1) using `MqttPahoMessageDrivenChannelAdapter`.
- Connects with configured username/password (`app.mqtt.*`), automatic reconnect enabled, and dedicated client IDs for inbound/outbound channels.
- Publishes responses dynamically to `smartscale/v1/devices/{deviceId}/measurements/profiled` or `.../failed` (QoS 1) via `MqttPahoMessageHandler`.
- Can be toggled cleanly via `app.mqtt.enabled=true|false` (e.g., disabled in pure REST unit tests, enabled in full integration tests and runtime).

### 5.4 Inference HTTP Adapter
- Uses Spring 6 `RestClient` targeting `app.inference.base-url` (e.g., `http://face-inference:8000`) with configurable connect timeout (`3s`) and read timeout (`15s`).
- Forwards multipart file bytes to `POST /v1/embeddings/extract` and maps `200`, `422`, and `5xx`/network errors into domain results or typed exceptions.

---

## 6. Configuration & Packaging

- **Profiles**:
  - `application.yml` — base defaults driven by environment variables (`SPRING_DATASOURCE_*`, `MQTT_*`, `INFERENCE_BASE_URL`, `CORS_ALLOWED_ORIGINS`, `BIOMETRICS_MAX_COSINE_DISTANCE`).
  - `application-dev.yml` — enables SQL logging and optional dev seed migration path.
  - `application-test.yml` — Testcontainers defaults.
- **Gradle Packaging**: `tasks.jar { enabled = false }` so `build/libs/` outputs only the executable Spring Boot fat JAR for clean multi-stage Docker builds.
- **Actuator**: Exposes `/actuator/health` (including DB and inference/MQTT readiness indicators) and `/actuator/info`.
