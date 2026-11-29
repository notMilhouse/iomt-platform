# Smart Scale IoT Platform — Documentation Index

Authoritative architecture specifications and phased implementation plans for the Smart Scale IoT Platform.

---

## Implementation Status

| Phase | Scope | Status |
|---|---|---|
| **Phase 1** | Unified Docker Compose, hardened Mosquitto, `face-core` & FastAPI Face Inference Service | Implemented & Verified |
| **Phase 2** | `HubService` (Kotlin + Spring Boot 3.5), Flyway `pgvector(512)` schema, photo upload → embedding extraction, REST/OpenAPI | Implemented & Verified |
| **Phase 3** | Spring Integration MQTT adapter, SSE live stream, Python Webcam Edge Client (`70–90 kg` + shared `face-core`) | Implemented & Verified |
| **Phase 4** | Vite 6 + React 19 + TypeScript Web Dashboard, multi-photo & webcam enrollment, Recharts analytics, live SSE, Nginx Docker | Implemented & Verified |
| **Phase 5** | JWT auth & RBAC, MQTTS/HTTPS, Device Registry, Unassigned Queue, Multi-Metric IoMT & Module/Cluster generalization | Implemented & Verified |
| **Phase 6** | Unified ESP32-S3 physical hardware firmware (HX711 linear calibration + 100% on-device `esp-dl` inference) & `edge-builder` CLI | Implemented & Verified (Host C++ & Builder Tests; Ready for Bench Flash) |

---

## Specifications (`docs/specs/`)

| # | Document | Summary |
|---|---|---|
| 00 | [00-system-overview.md](./specs/00-system-overview.md) | System vision, 3-layer architecture, component ownership, topology, and NFRs |
| 01 | [01-orchestration-and-contracts.md](./specs/01-orchestration-and-contracts.md) | End-to-end sequence flows, `smartscale/v1` MQTT schemas, REST/SSE/Inference contracts, Docker Compose |
| 02 | [02-database-and-storage.md](./specs/02-database-and-storage.md) | PostgreSQL 17 + `pgvector(512)`, Flyway migrations, HNSW indexing, cosine search thresholding |
| 03 | [03-hub-service-api.md](./specs/03-hub-service-api.md) | Kotlin/Spring Boot Hexagonal Architecture, domain invariants, REST/MQTT/SSE adapters, Testcontainers |
| 04 | [04-face-inference-service.md](./specs/04-face-inference-service.md) | Shared `face-core` (`buffalo_s`: SCRFD + MobileFaceNet 512-d) and FastAPI extraction service |
| 05 | [05-web-dashboard.md](./specs/05-web-dashboard.md) | Vite + React + TypeScript dashboard architecture, face enrollment UX, Recharts, SSE, Nginx proxy |
| 06 | [06-fog-and-edge-layer.md](./specs/06-fog-and-edge-layer.md) | Hardened Mosquitto broker, hardware-agnostic 6-state edge FSM, Python webcam client, edge evolution |
| 07 | [07-security-and-auth.md](./specs/07-security-and-auth.md) | Phase 5: JWT/Spring Security, household scoping, SSE tickets, MQTTS (`8883`), Nginx HTTPS |
| 08 | [08-iomt-modules-clusters.md](./specs/08-iomt-modules-clusters.md) | Phase 5: Device registry, unassigned queue, modality/sensor abstraction, `iomt/v1` clusters, manifest builder, Cassandra path |
| 09 | [09-esp32-s3-firmware.md](./specs/09-esp32-s3-firmware.md) | Phase 6: Unified ESP32-S3-CAM firmware, HX711 linear calibration, partitions, 100% on-device `esp-dl` inference & vector parity |

---

## Phased Implementation Plans (`docs/plans/`)

| # | Document | Scope |
|---|---|---|
| 00 | [00-implementation-roadmap.md](./plans/00-implementation-roadmap.md) | Master 6-phase dependency graph, milestones, and standards |
| 01 | [01-phase1-infra-db-inference.md](./plans/01-phase1-infra-db-inference.md) | Phase 1 task checklist: Infra, Mosquitto, `face-core` & FastAPI Inference |
| 02 | [02-phase2-hub-service-embeddings.md](./plans/02-phase2-hub-service-embeddings.md) | Phase 2 task checklist: `HubService` API, Flyway, `pgvector` & photo enrollment |
| 03 | [03-phase3-mqtt-and-edge-simulator.md](./plans/03-phase3-mqtt-and-edge-simulator.md) | Phase 3 task checklist: MQTT orchestration, SSE & Python webcam edge client |
| 04 | [04-phase4-web-dashboard.md](./plans/04-phase4-web-dashboard.md) | Phase 4 task checklist: Vite + TypeScript Web Dashboard & containerization |
| 05 | [05-phase5-security-and-iomt.md](./plans/05-phase5-security-and-iomt.md) | Phase 5 task checklist: Auth, TLS, Device Registry, Unassigned Queue & IoMT Modules/Clusters |
| 06 | [06-phase6-esp32-hardware.md](./plans/06-phase6-esp32-hardware.md) | Phase 6 task checklist: ESP32-S3 unified firmware, calibration & on-device `esp-dl` |

---

## Quick Start (Current Stack — Phases 1–4)

```bash
# 1. Configure local environment
cp .env.example .env

# 2. Build and start all services (postgres, mosquitto, face-inference, hub-service, web-dashboard)
docker compose up -d --build --wait

# 3. Open the Web Dashboard (http://localhost:${WEB_PORT:-3000}) and enroll a profile + face photos

# 4. Run the Python Webcam Edge Client
uv run --directory prod/edge/simulator smart-scale-sim --env-file ../../../.env
```
