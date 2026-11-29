# Master Implementation Roadmap

## 1. Execution Strategy

The platform is delivered in **six incremental phases**, each ending in a verifiable, runnable vertical slice:

1. **Software-first priority**: Phases 1–4 deliver the complete software platform—starting with **photo upload and real 512-d face embedding extraction** (Phases 1–2), followed by **MQTT event orchestration + the Python webcam edge client** (Phase 3), and **modernized Web Dashboard analytics** (Phase 4).
2. **Enterprise & Research Extensibility**: Phase 5 adds authentication, TLS, and generalized multi-sensor IoMT telemetry support.
3. **Physical Hardware Integration Last**: Phase 6 builds the unified ESP32-S3 firmware on top of the exact MQTT contract validated in Phase 3.

---

## 2. Phase Dependency Graph

```mermaid
flowchart LR
    P1["Phase 1<br/>Infra, DB &<br/>Face Inference"] --> P2["Phase 2<br/>HubService API &<br/>Photo Embeddings"]
    P2 --> P3["Phase 3<br/>MQTT Orchestration &<br/>Python Webcam Client"]
    P2 --> P4["Phase 4<br/>Vite + TS Dashboard &<br/>Charts / Enrollment UI"]
    P3 --> P4
    P4 --> P5["Phase 5<br/>Security Hardening &<br/>IoMT Extensibility"]
    P3 --> P6["Phase 6<br/>ESP32-S3 Physical<br/>Edge Firmware"]
```

---

## 3. Phase Summary & Exit Criteria

| Phase | Plan Document | Primary Deliverable | Exit Gate / Definition of Done |
|---|---|---|---|
| **Phase 1** | [01-phase1-infra-db-inference.md](./01-phase1-infra-db-inference.md) | Unified Compose stack, PostgreSQL + `pgvector(512)` schema, shared `face-core` library & FastAPI Face Inference Service | `POST /v1/embeddings/extract` returns deterministic L2-normalized 512-d float32 vectors from test portraits; unit & API tests pass. |
| **Phase 2** | [02-phase2-hub-service-embeddings.md](./02-phase2-hub-service-embeddings.md) | `HubService` (Kotlin/Spring Boot) with Flyway, `pgvector` HNSW search, REST CRUD, photo upload → embedding persistence, OpenAPI, Testcontainers tests | Uploading a real photo via `POST /api/profiles/{id}/embeddings` stores a 512-d embedding; `POST /api/embeddings/search` matches the right profile within threshold and rejects strangers. |
| **Phase 3** | [03-phase3-mqtt-and-edge-simulator.md](./03-phase3-mqtt-and-edge-simulator.md) | Hardened Mosquitto (auth/ACLs), `HubService` Spring Integration MQTT adapter + SSE stream, Python Webcam Edge Client (`70–90 kg` + webcam face capture) | Stepping in front of host webcam & pressing `SPACE` publishes a weigh-in over MQTT, matches the enrolled profile in PostgreSQL, persists the measurement, returns `profiled` ack, and emits an SSE event. |
| **Phase 4** | [04-phase4-web-dashboard.md](./04-phase4-web-dashboard.md) | Vite + React + TypeScript dashboard with multi-photo & webcam enrollment, embedding manager, Recharts trends, KPI cards, live SSE updates, Docker + nginx | Full end-to-end user journey works in browser (`localhost:3000`): create profile → enroll photos → trigger webcam weigh-in → see live chart & table update immediately. |
| **Phase 5** | [05-phase5-security-and-iomt.md](./05-phase5-security-and-iomt.md) | JWT auth + login UI, optional MQTTS/TLS, device registry, generalized multi-metric IoMT model, unassigned measurement review queue | Authenticated multi-user access works; platform ingests non-weight metrics cleanly; low-confidence weigh-ins can be claimed in the UI. |
| **Phase 6** | [06-phase6-esp32-hardware.md](./06-phase6-esp32-hardware.md) | Unified ESP-IDF 5.5+ ESP32-S3 firmware with HX711 linear calibration, auto-tare, median/stability filter, camera PSRAM capture, SNTP, MQTT FSM | Physical smart scale hardware completes a stabilized weigh-in and appears identically to the simulator in `HubService` and the Web Dashboard. |

---

## 4. Engineering Standards Across All Phases

- **No Secrets in Git**: Keep `.env` untracked via `.gitignore`; document every variable in `.env.example`.
- **Contract-First Development**: Any change to REST DTOs, MQTT payloads, or DB schemas is updated in `docs/specs/` alongside code changes.
- **Automated Verification**: Every phase includes automated tests (pytest, JUnit + Testcontainers, Vitest) that run cleanly in local dev and CI.
- **Clean Commits**: Keep commits small, focused per task, and atomic with passing tests.
