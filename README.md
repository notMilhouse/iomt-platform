# Smart Scale IoT Platform

Implementation repository for the **IoT Smart Scale Proof of Concept for Smart Homes** — a three-layer Edge → Fog → Application platform combining HX711 weight acquisition, privacy-preserving facial biometric embeddings (`pgvector`), MQTT messaging, and a React weight-tracking dashboard.

> Companion academic thesis repository: [notMilhouse/bachelor-thesis-writing](https://github.com/notMilhouse/bachelor-thesis-writing)

## Architecture (`v1.0.0`)

- **Edge (`prod/edge/esp32_scale/`)**: ESP32-S3 firmware with HX711 linear calibration, 5-sample median + moving-average filter, PSRAM camera capture, `esp-dl` MobileFaceNet embedding extraction, and 6-state MQTT FSM (`MeasurementTakenUnprofiled`, `MeasurementRegisteredProfiled`, `MeasurementFailedUnprofiled`).
- **Fog (`prod/fog/`)**: Eclipse Mosquitto MQTT broker.
- **Application (`prod/app/`)**:
  - `api/` — `HubService` (Kotlin + Spring Boot Hexagonal API + `pgvector` cosine matching + MQTT adapter)
  - `inference/` — FastAPI + ONNX (`face-core`) in-memory face embedding extraction service
  - `db/` — PostgreSQL 17 + `pgvector` schema and initialization scripts
  - `web/weight-tracker-dashboard/` — React dashboard for profile management, photo enrollment, and weight history

## Quick Start

```bash
cp .env.example .env
docker compose up -d --build
```
