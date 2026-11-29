# Smart Scale IoT Platform

Implementation repository for the **Smart Scale IoT Platform** — a privacy-by-design Edge → Fog → Application platform combining biometric identification (`pgvector` + ONNX), hardened MQTT v5 event orchestration, real-time SSE updates, and a TypeScript analytics dashboard.

> Companion academic thesis repository: [notMilhouse/bachelor-thesis-writing](https://github.com/notMilhouse/bachelor-thesis-writing)

## Architecture (`v2.0.0`)

- **Edge (`prod/edge/`)**: Unified ESP32-S3 firmware (`esp32_scale/`) + Python Webcam Edge Simulator (`simulator/`) sharing `face-core` over `smartscale/v1` MQTT v5.
- **Fog (`prod/fog/`)**: Hardened Eclipse Mosquitto broker with credentials and least-privilege topic ACLs.
- **Application (`prod/app/`)**:
  - `api/` — `HubService` (Kotlin + Spring Boot 3.5, Flyway `pgvector(512)`, RFC 7807 `ProblemDetail`, OpenAPI/Swagger, MQTT adapter, SSE stream, Testcontainers)
  - `inference/` — FastAPI + InsightFace/ONNX (`face-core`) in-memory embedding service
  - `web/weight-tracker-dashboard/` — Vite 6 + React 19 + TypeScript dashboard with Recharts trends, multi-photo & webcam enrollment, live SSE updates, and Nginx reverse proxy
- **Documentation (`docs/`)**: Layer specifications and phased implementation plans.

## Quick Start

```bash
cp .env.example .env
docker compose up -d --build --wait
uv run --directory prod/edge/simulator smart-scale-sim --env-file ../../../.env
```
