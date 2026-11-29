# Phase 3 Plan: MQTT Event Orchestration & Python Webcam Edge Client

**Reference Specs**: [01-orchestration-and-contracts.md](../specs/01-orchestration-and-contracts.md), [03-hub-service-api.md](../specs/03-hub-service-api.md), [06-fog-and-edge-layer.md](../specs/06-fog-and-edge-layer.md)

## Objective

Bring the Fog and Virtual Edge layers online: harden Mosquitto with authentication and ACLs, wire `HubService` into Mosquitto via Spring Integration MQTT + SSE live events, and build the Python Webcam Edge Client (`70.00–90.00 kg` simulated weight + live webcam embedding extraction) so full end-to-end weigh-ins execute without physical hardware.

---

## Task Checklist

### 3.1 Hardened Mosquitto Fog Broker (`prod/fog/`)
- [ ] **T3.1.1**: Update `prod/fog/mosquitto.conf` with `allow_anonymous false`, `password_file`, `acl_file`, `log_dest stdout`, focused log levels (`error`, `warning`, `notice`, `connection`), and persistence in named Docker volume.
- [ ] **T3.1.2**: Create `prod/fog/acl.conf` granting `hub-service` access to `smartscale/v1/devices/+/measurements/#` and `+/status`, and restricting device users via `pattern readwrite smartscale/v1/devices/%u/#`.
- [ ] **T3.1.3**: Add a small provisioning entrypoint/script (`prod/fog/init-auth.sh`) generating the Mosquitto password file from environment variables (`MQTT_HUB_USER`, `MQTT_HUB_PASS`, `MQTT_DEVICE_USER`, `MQTT_DEVICE_PASS`) at startup so credentials stay out of git.
- [ ] **T3.1.4**: Connect `mosquitto` into root `docker-compose.yml` on `smart_scale_net` with healthcheck.

### 3.2 HubService MQTT Adapter & SSE Live Stream (`prod/app/api/`)
- [ ] **T3.2.1**: Add `spring-boot-starter-integration` and `spring-integration-mqtt` configuration (`infrastructure/mqtt/MqttConfig.kt`) toggled by `app.mqtt.enabled`, connecting to Mosquitto with credentials, automatic reconnect, QoS 1 inbound subscription on `smartscale/v1/devices/+/measurements/unprofiled`, and dynamic-topic outbound publisher.
- [ ] **T3.2.2**: Define MQTT DTOs (`UnprofiledMeasurementMessage`, `ProfiledMeasurementMessage`, `FailedMeasurementMessage`) matching the `smartscale/v1` contract.
- [ ] **T3.2.3**: Implement `WeighInOrchestrationService`:
  - Validate payload (`weightKg`, `embedding.size == 512`, `modelVersion`).
  - Run thresholded `pgvector` cosine match.
  - On match: persist `Measurement` (`sourceDeviceId`, `matchDistance`), publish `measurements/profiled`, broadcast `measurement.recorded` SSE event.
  - On no match: publish `measurements/failed` (`reason = NO_PROFILE_MATCH`, `bestDistance`, `retryAllowed = true`), broadcast `measurement.failed` SSE event.
- [ ] **T3.2.4**: Implement `SseEventController` (`GET /api/events/stream`) and `SseBroadcaster` with 30s keep-alive heartbeats and safe emitter lifecycle cleanup.
- [ ] **T3.2.5**: Add end-to-end integration test using Testcontainers (`pgvector` + `eclipse-mosquitto:2.0`) verifying both the `profiled` happy path and the `failed` (`NO_PROFILE_MATCH`) retry path.

### 3.3 Python Webcam Edge Client (`prod/edge/simulator/`)
- [ ] **T3.3.1**: Initialize `prod/edge/simulator/pyproject.toml` with `uv`, referencing `face-core` (`../app/inference` path dependency) plus `opencv-python`, `paho-mqtt>=2.1`, `pydantic-settings`, and `rich`.
- [ ] **T3.3.2**: Implement `simulator/config.py` supporting env vars and CLI flags (`--broker-host`, `--broker-port`, `--username`, `--password`, `--device-id`, `--camera`, `--min-weight 70.0`, `--max-weight 90.0`, `--weight`, `--max-retries 3`, `--headless`, `--image`).
- [ ] **T3.3.3**: Implement `simulator/mqtt_client.py` wrapping Paho MQTT v5 with credentials, LWT (`status: "offline"`), online birth message, subscriptions to `.../measurements/profiled` and `.../measurements/failed`, and thread-safe correlation future/event matching by `correlationId`.
- [ ] **T3.3.4**: Implement `simulator/fsm.py` executing the edge FSM:
  - Sample weight uniformly in `[70.00, 90.00] kg` (rounded to `0.01 kg`) or use fixed `--weight`.
  - Extract 512-d embedding from webcam frame (or `--image` file) via shared `face_core.FaceExtractor`.
  - Publish `measurements/unprofiled` with UTC ISO-8601 `measuredAt` and `correlationId`.
  - Wait up to `10s` for ack; on `failed` with `retryAllowed=true` and `attempt < maxRetries`, pause `1s`, capture a new frame, and retry.
- [ ] **T3.3.5**: Implement `simulator/cli.py` with:
  - Interactive OpenCV live preview window (`SPACE` to weigh in, live bounding-box overlay, on-screen ack/retry banner, `Q` to quit cleanly).
  - Headless/image mode (`--headless --image sample.jpg`) for scripted verification.
- [ ] **T3.3.6**: Add unit tests for FSM retry behavior, weight bounds (`70.00 <= w <= 90.00`), and MQTT payload serialization.

### 3.4 End-to-End Verification
- [ ] **T3.4.1**: Enroll a user via `POST /api/profiles/{id}/embeddings` using a real portrait photo.
- [ ] **T3.4.2**: Launch `uv run smart-scale-sim` on the host, step in front of the webcam, press `SPACE`, and verify:
  - Simulator extracts embedding locally and publishes weight in `70–90 kg`.
  - `HubService` matches the enrolled profile, persists the measurement, replies on `measurements/profiled`, and pushes `measurement.recorded` over `/api/events/stream`.
- [ ] **T3.4.3**: Verify negative test: trigger weigh-in with an unenrolled face and confirm `measurements/failed` (`NO_PROFILE_MATCH`) triggers automatic retries up to `maxRetries` without polluting any enrolled profile.

---

## Exit Criteria

- Full software IoT loop (`Webcam Simulator → Mosquitto → HubService → PostgreSQL → Mosquitto & SSE`) operates reliably end-to-end.
- Both `HubService` MQTT Testcontainers tests and `simulator` unit tests pass.
- Mosquitto rejects unauthenticated connections and enforces device topic ACLs.
