# Smart Scale & IoMT Cluster Platform

Full-stack, privacy-by-design **Edge → Fog → Application** IoMT platform evolved from an IoT smart scale proof of concept into a secure, multi-metric, cluster-ready system.

> Companion academic thesis repository: [notMilhouse/bachelor-thesis-writing](https://github.com/notMilhouse/bachelor-thesis-writing)

## Highlights (`v3.0.0`)

- **Edge Layer (`prod/edge/`)**:
  - `firmware/` — Unified ESP-IDF 5.5+ C++17 firmware for **ESP32-S3** with HX711 linear 2-point NVS calibration, 5-sample median + moving-average filter, PSRAM RGB565 QVGA camera capture, **100% on-device `esp-dl` MobileFaceNet** (`espdl:mfn_s8:v1`), SNTP + MQTT v5 (`smartscale/v1` & `iomt/v1`), direct on-device enrollment, and native Linux C++17 host tests (`test_host/`).
  - `simulator/` — Python Webcam Edge Client (`smart-scale-sim`) sharing `face-core` (`buffalo_s:w600k_mbf:v1`), supporting random `70–90 kg` weigh-ins, `--protocol iomt` extra metrics, and MQTTS TLS.
  - `manifests/` & `builder/` — Declarative YAML module manifests (`schema.json`) and interactive **`edge-builder`** CLI with ESP32-S3 GPIO/PSRAM/camera pin-safety validation, Kconfig/header/NVS CSV generation, and Docker/native `idf.py` build orchestration.
- **Fog Layer (`prod/fog/`)**:
  - Hardened Eclipse Mosquitto 2.0 broker with username/password provisioning, least-privilege `smartscale/v1` + `iomt/v1` topic ACLs, and optional MQTTS TLS 1.3 (`generate-certs.sh`).
- **Application Layer (`prod/app/`)**:
  - `api/` — `HubService` (Kotlin 2.1 + Spring Boot 3.5 Hexagonal API, Flyway `V1–V5` + PostgreSQL 17 `pgvector(512)` HNSW, JWT/RBAC + `HttpOnly` refresh token rotation + household scoping, single-use SSE tickets, MQTT device registry & LWT presence, attempt-3 unassigned measurement review queue, multi-metric IoMT `health_metric`, OpenAPI/Swagger, Micrometer Prometheus metrics, and Testcontainers suites).
  - `inference/` — Shared `face-core` Python library + FastAPI ONNX in-memory extraction service (zero image persistence).
  - `web/weight-tracker-dashboard/` — Vite 6 + React 19 + TypeScript + Tailwind dashboard with JWT auth, Recharts weight & IoMT trend analytics, multi-photo & browser webcam face enrollment, Unassigned Queue, live Devices fleet view, SSE real-time updates, and Nginx reverse proxy.
- **Specifications & Plans (`docs/`)**: Complete layer specifications and phased roadmaps ([docs/README.md](./docs/README.md)).
- **Roadmap & Verticals ([ROADMAP.md](./ROADMAP.md))**: Upcoming releases, CI/CD, hierarchical topology (`Module → Cluster → Zone → Site`), and research tracks.
- **Architecture Proposals**: [01 — Hierarchical Topology & Storage Engine Selection (PostgreSQL vs. TimescaleDB vs. Cassandra/ScyllaDB)](./docs/proposals/01-hierarchical-topology-and-storage.md).

## Quick Start

```bash
# 1. Configure environment variables
cp .env.example .env

# 2. Build and start the full stack (postgres, mosquitto, face-inference, hub-service, web-dashboard)
docker compose up -d --build --wait

# 3. Open the dashboard (http://localhost:${WEB_PORT:-3000}), register an account, create a profile & enroll face photos

# 4. Run the Python webcam edge client
uv run --directory prod/edge/simulator smart-scale-sim --env-file ../../../.env
```

## Release History

- **`v1.0.0`** — Complete Smart Scale IoT Proof of Concept across Edge, Fog, and Application layers.
- **`v2.0.0`** — Core platform refactor (Vite/TypeScript dashboard, Flyway/OpenAPI/SSE `HubService`, hardened Mosquitto ACLs) and Python Webcam Edge Simulator.
- **`v3.0.0`** — Security (JWT/RBAC, MQTTS TLS), Fleet Device Registry, Unassigned Review Queue, Multi-Metric IoMT (`iomt/v1`), Prometheus observability, Declarative Manifests, Interactive `edge-builder` CLI, and unified `iomt/v1` ESP32-S3 firmware.
