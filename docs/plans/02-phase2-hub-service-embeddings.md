# Phase 2 Plan: HubService Core API & Photo-to-Embedding Pipeline

**Reference Specs**: [01-orchestration-and-contracts.md](../specs/01-orchestration-and-contracts.md), [02-database-and-storage.md](../specs/02-database-and-storage.md), [03-hub-service-api.md](../specs/03-hub-service-api.md)

## Objective

Deliver a rock-solid, tested `HubService` (Kotlin + Spring Boot 3.5) with Flyway-managed `pgvector(512)` persistence, complete profile/measurement/embedding REST endpoints, real photo upload → Face Inference Service embedding extraction, and thresholded cosine similarity search.

---

## Task Checklist

### 2.1 Gradle Build, Packaging & Configuration
- [ ] **T2.1.1**: Align `prod/app/api/build.gradle.kts` and Gradle wrapper (`8.14.x`): unified Kotlin plugin version across `jvm`, `plugin.spring`, and `plugin.jpa`; include `spring-boot-starter-web`, `spring-boot-starter-data-jpa`, `spring-boot-starter-validation`, `spring-boot-starter-actuator`, `flyway-core`, `flyway-database-postgresql`, `org.hibernate.orm:hibernate-vector`, `springdoc-openapi-starter-webmvc-ui`, and Testcontainers test dependencies.
- [ ] **T2.1.2**: Configure `tasks.jar { enabled = false }` so `build/libs/` outputs only the executable Spring Boot fat JAR; verify multi-stage `prod/app/api/Dockerfile` builds cleanly.
- [ ] **T2.1.3**: Migrate configuration to `application.yml`, `application-dev.yml`, and `application-test.yml` driven by environment variables (`SPRING_DATASOURCE_*`, `INFERENCE_BASE_URL`, `CORS_ALLOWED_ORIGINS`, `BIOMETRICS_MAX_COSINE_DISTANCE`, `BIOMETRICS_ACTIVE_MODEL_VERSION`).
- [ ] **T2.1.4**: Configure `CorsConfig` under `package org.tcc.api.infrastructure.config` reading `app.cors.allowed-origins` as the centralized CORS policy for the API.

### 2.2 Flyway Migrations & PostgreSQL Persistence
- [ ] **T2.2.1**: Create `src/main/resources/db/migration/V1__initial_schema.sql` defining `vector` extension, `profile`, `profile_measurement` (`DECIMAL(5,2) CHECK (weight_value > 0)`, `source_device_id`, `match_distance`, `TIMESTAMPTZ`), `profile_embedding` (`VECTOR(512) NOT NULL`, `model_version`, `detection_confidence`), and B-tree + HNSW (`vector_cosine_ops`) indexes.
- [ ] **T2.2.2**: Create optional dev-only seed migration under `src/main/resources/db/seed/` with valid 512-d normalized vectors and UTC timestamps (activated only in `dev` profile).
- [ ] **T2.2.3**: Implement clean JPA entities (`ProfileJPAEntity`, `MeasurementJPAEntity`, `EmbeddingJPAEntity`) using `java.time.Instant` for timestamps and `@JdbcTypeCode(SqlTypes.VECTOR)` with `FloatArray` for embeddings, verified against `ddl-auto=validate`.
- [ ] **T2.2.4**: Implement `SpringDataEmbeddingRepository` native cosine similarity query filtering by `model_version` and `<= :maxDistance`, returning the closest `EmbeddingMatch(profileId, profileName, cosineDistance)`.
- [ ] **T2.2.5**: Implement domain repository adapters (`JPAProfileRepository`, `JPAMeasurementRepository`, `JPAEmbeddingRepository`) with clean single-pass queries, chronological sorting (`measuredAt DESC`), and aggregate counts (`embeddingCount`, `measurementCount`).

### 2.3 Domain Models, Application Services & Inference Client
- [ ] **T2.3.1**: Finalize pure Kotlin domain models (`Profile`, `Measurement`, `Embedding`, `EmbeddingMatch`) with strict `init` invariants (trimmed non-blank name `<= 100`, `weightKg > 0`, `featureVector.size == 512`).
- [ ] **T2.3.2**: Define `EmbeddingExtractorPort` in `domain/embedding/` and implement `HttpEmbeddingExtractorAdapter` in `infrastructure/inference/` using Spring `RestClient` calling `POST {baseUrl}/v1/embeddings/extract` with timeouts and typed error translation (`422` → `FaceExtractionException`, network/5xx → `InferenceServiceUnavailableException`).
- [ ] **T2.3.3**: Implement `ProfileService`, `MeasurementService`, and `EmbeddingService` (`enrollFromImage`, `listByProfile`, `searchByVector`, `deleteEmbedding`).

### 2.4 REST Controllers, Validation & Error Handling
- [ ] **T2.4.1**: Implement `GlobalExceptionHandler` (`@RestControllerAdvice`) returning RFC 7807 `ProblemDetail` payloads for `400`, `404`, `413`, `422` (including `errorCode`), and `503`.
- [ ] **T2.4.2**: Implement `ProfileController` (`/api/profiles`), `MeasurementController` (`/api/measurements` + `/by-profile/{profileId}`), and `EmbeddingController`:
  - `POST /api/profiles/{profileId}/embeddings` (`multipart/form-data`, part `file`)
  - `GET /api/profiles/{profileId}/embeddings`
  - `POST /api/embeddings/search` (`{ embedding, modelVersion }`)
  - `DELETE /api/embeddings/{id}`
- [ ] **T2.4.3**: Apply Jakarta `@Valid` annotations (`@NotBlank`, `@Size(max = 100)`, `@DecimalMin("0.01")`, `@DecimalMax("999.99")`) across all request DTOs and add OpenAPI annotations for `/swagger-ui.html`.
- [ ] **T2.4.4**: Add `hub-service` service to root `docker-compose.yml` depending on healthy `postgres` and `face-inference`.

### 2.5 Automated Testing & End-to-End Verification
- [ ] **T2.5.1**: Add unit tests for domain invariants and application services (`ProfileServiceTest`, `EmbeddingServiceTest`, `MeasurementServiceTest`).
- [ ] **T2.5.2**: Add Testcontainers integration tests (`pgvector/pgvector:pg17`) verifying Flyway migrations, `FloatArray` vector persistence, HNSW cosine similarity matching (match within threshold, reject above threshold, reject mismatched `modelVersion`), and cascade deletes.
- [ ] **T2.5.3**: Add `MockMvc` / `WebTestClient` integration tests verifying photo upload flow (with mocked `EmbeddingExtractorPort`) and RFC 7807 error responses (`400`, `404`, `422`).
- [ ] **T2.5.4**: Run live smoke test with Docker Compose (`postgres` + `face-inference` + `hub-service`): create a profile, upload a real portrait photo via `POST /api/profiles/{id}/embeddings`, inspect `/swagger-ui.html`, and verify a second photo of the same person matches via `POST /api/embeddings/search`.

---

## Exit Criteria

- `./gradlew test` passes cleanly (unit + Testcontainers integration tests).
- Photo upload end-to-end (`HubService` → `Face Inference Service` → `PostgreSQL pgvector`) persists valid 512-d embeddings and accurately matches the enrolled profile.
- `docker compose up -d postgres face-inference hub-service` reports all three containers healthy.
