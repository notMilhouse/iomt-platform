# System Overview Specification

## 1. Purpose & Vision

The **Smart Scale IoT Platform** is a modular, privacy-by-design smart-home health monitoring system that automatically measures a user's body weight, identifies the user via facial biometrics, and records longitudinal health metrics in a local-first web dashboard.

The platform is engineered around four core principles:

1. **Privacy-by-Design**: Raw facial images are never persisted to disk or databases. Biometric identity is represented exclusively as compact, L2-normalized numerical feature vectors (embeddings) extracted at the edge or in an ephemeral in-memory inference service.
2. **Hardware-Agnostic Edge Abstraction**: Physical microcontrollers and software edge clients communicate over the exact same MQTT event contract. Software development, verification, and demonstrations operate end-to-end using a Python webcam edge client, allowing physical ESP32-S3 hardware to plug into the platform seamlessly without backend changes.
3. **Hexagonal & Event-Driven Architecture**: Core domain logic in `HubService` is isolated behind explicit ports and adapters, combining asynchronous MQTT event ingestion with synchronous REST and real-time web interfaces.
4. **IoMT Extensibility**: While weight tracking is the primary workload, domain models, event envelopes, and storage schemas are structured to expand into broader Internet of Medical Things (IoMT) telemetry (e.g., BMI, body composition, blood pressure, glucose).

---

## 2. Three-Layer Architecture

```mermaid
flowchart TB
    subgraph Edge["Edge Layer (Hardware-Agnostic)"]
        Sim["Python Webcam Edge Client<br/>(OpenCV + Shared Face Model + Weight Generator)"]
        ESP["ESP32-S3 Smart Scale<br/>(HX711 Load Cells + Camera + On-Device/Edge Inference)"]
    end

    subgraph Fog["Fog Layer (Local LAN Hub)"]
        Broker["Eclipse Mosquitto<br/>(MQTT v5 Broker + Auth/ACL)"]
    end

    subgraph App["Application Layer"]
        Hub["HubService<br/>(Kotlin + Spring Boot 3.5<br/>Hexagonal API + MQTT Adapter + SSE)"]
        Inf["Face Inference Service<br/>(Python + FastAPI + ONNX/InsightFace)"]
        DB[("PostgreSQL 17 + pgvector<br/>(Profiles, Measurements, HNSW Embeddings)")]
        Web["Web Dashboard<br/>(Vite + React + TypeScript + Tailwind)"]
    end

    Sim -- "MQTT: unprofiled weigh-in" --> Broker
    ESP -. "MQTT: unprofiled weigh-in" .-> Broker
    Broker -- "MQTT subscribe" --> Hub
    Hub -- "MQTT ack / retry" --> Broker
    Broker -- "MQTT ack / retry" --> Sim
    Broker -. "MQTT ack / retry" .-> ESP

    Web -- "REST (CRUD, Photo Upload) & SSE" --> Hub
    Hub -- "HTTP: Extract Embedding" --> Inf
    Hub -- "JPA + pgvector Cosine Search" --> DB
```

---

## 3. Component Ownership Matrix

| Component | Technology | Primary Responsibility | Owns State? |
|---|---|---|---|
| **Edge Client (Simulator)** | Python 3.12+, OpenCV, ONNX Runtime, Paho MQTT | Captures webcam frames, extracts 512-d face embeddings via shared `face-core` module, generates simulated weight (`70.00–90.00 kg`), runs the edge weigh-in FSM over MQTT. | No (stateless client) |
| **Edge Hardware (Target)** | ESP32-S3, ESP-IDF 5.5+, HX711, OV2640/OV3660 | Acquires stabilized weight from Wheatstone bridge load cells, captures face frame, emits the identical MQTT weigh-in contract. | NVS config & calibration only |
| **Fog Broker** | Eclipse Mosquitto 2.0 (Docker) | Local LAN pub/sub message routing with authentication, topic ACLs, and Last Will & Testament (LWT) device presence. | Retained / session state |
| **Face Inference Service** | Python 3.12+, FastAPI, InsightFace/ONNX Runtime | Ephemeral in-memory face detection, 5-point alignment, and 512-d embedding extraction for dashboard photo enrollment. | No (model cache only; never persists images) |
| **HubService** | Kotlin, Spring Boot 3.5, Spring Data JPA, Spring Integration MQTT | Sole owner of domain rules and PostgreSQL access; exposes REST API & SSE live stream; consumes/publishes MQTT events; performs `pgvector` similarity matching. | Yes (via PostgreSQL) |
| **Database** | PostgreSQL 17 + `pgvector` + Flyway | Stores profiles, weight measurements, and HNSW-indexed 512-d facial embeddings. | Yes (System of Record) |
| **Web Dashboard** | Vite, React, TypeScript, Tailwind CSS, Recharts | User interface for profile management, photo/webcam enrollment, embedding management, weight analytics, and live updates. | Client UI state only |

---

## 4. Target Repository Topology

```text
tcc/
├── docker-compose.yml              # Unified local orchestration (db, mosquitto, face-inference, hub-service, web)
├── .env.example                    # Documented environment variable template
├── docs/
│   ├── specs/                      # Authoritative layer & contract specifications
│   └── plans/                      # Phased implementation roadmap and task plans
└── prod/
    ├── app/
    │   ├── api/                    # HubService (Kotlin + Spring Boot + Flyway)
    │   ├── db/                     # PostgreSQL + pgvector container config & utilities
    │   ├── inference/              # Shared face-core Python package + FastAPI Face Inference Service
    │   └── web/
    │       └── weight-tracker-dashboard/   # Vite + React + TypeScript Dashboard
    ├── fog/                        # Eclipse Mosquitto config, ACLs, and broker benchmarks
    └── edge/
        ├── simulator/              # Python Webcam Edge Client (uses shared face-core)
        └── firmware/               # Unified ESP32-S3 ESP-IDF firmware (Phase 6)
```

---

## 5. Non-Functional Requirements

| Category | Target Requirement |
|---|---|
| **End-to-End Weigh-In Latency** | < 500 ms P95 from MQTT publish to PostgreSQL persistence and ack delivery on LAN (excluding camera capture). |
| **Embedding Parity** | Dashboard enrollment and Edge clients MUST use the exact same detection, alignment, model weights (`buffalo_s` / MobileFaceNet `w600k_mbf`), and L2-normalization pipeline. |
| **Privacy** | Uploaded photos and webcam frames are processed strictly in memory and discarded immediately after embedding extraction. |
| **Unit Consistency** | All stored and transmitted weights use **kilograms (`kg`)** as `decimal(5, 2)` (range `0.01–999.99 kg`). Unit conversions (e.g., `g`, `lb`) happen strictly in presentation layers. |
| **Time Consistency** | All timestamps are transmitted as **ISO-8601 UTC (`Instant`)** strings (e.g., `2026-11-28T20:00:00Z`) and persisted as PostgreSQL `TIMESTAMPTZ`. |
| **Security Posture** | No committed secrets; all credentials supplied via environment variables; Mosquitto authentication and topic ACLs enabled; scoped CORS; strict multipart size and MIME validation. Full JWT/RBAC user authentication is scheduled as a dedicated phase. |
| **Observability** | Health endpoints (`/actuator/health`, `/health`), Docker healthchecks on every service, MQTT LWT device status, and structured JSON/key-value logging. |

---

## 6. Specification Index

- [01-orchestration-and-contracts.md](./01-orchestration-and-contracts.md) — End-to-end workflows, MQTT topic/payload contracts, REST APIs, and Docker Compose orchestration.
- [02-database-and-storage.md](./02-database-and-storage.md) — PostgreSQL + `pgvector` schema, Flyway migrations, HNSW indexing, and similarity query semantics.
- [03-hub-service-api.md](./03-hub-service-api.md) — Kotlin/Spring Boot Hexagonal Architecture, domain rules, REST/MQTT/SSE adapters, and testing.
- [04-face-inference-service.md](./04-face-inference-service.md) — Shared `face-core` module, ONNX/InsightFace pipeline, FastAPI contract, and error semantics.
- [05-web-dashboard.md](./05-web-dashboard.md) — Vite + React + TypeScript architecture, UI/UX workflows, charting, and real-time updates.
- [06-fog-and-edge-layer.md](./06-fog-and-edge-layer.md) — Mosquitto configuration, edge FSM contract, Python webcam simulator, and ESP32-S3 hardware target.
- [07-security-and-auth.md](./07-security-and-auth.md) — JWT authentication, RBAC, household scoping, SSE tickets, MQTTS, and Nginx HTTPS.
- [08-iomt-modules-clusters.md](./08-iomt-modules-clusters.md) — Device registry, unassigned review queue, modality/sensor abstraction, `iomt/v1` clusters, manifest builder, and pluggable Cassandra storage.
- [09-esp32-s3-firmware.md](./09-esp32-s3-firmware.md) — Unified ESP32-S3-CAM firmware, HX711 linear calibration, partitions, and 100% on-device `esp-dl` inference.
