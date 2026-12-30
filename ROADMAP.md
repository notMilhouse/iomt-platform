# Project Roadmap & Verticals

This roadmap tracks upcoming engineering, release, deployment, and research tasks organized by vertical.

---

## Release & Repository Vertical

- [x] `v1.0.0` — Complete Smart Scale IoT Proof of Concept (Edge, Fog, Application)
- [x] `v2.0.0` — Core Platform Refactor (Vite/TS Dashboard, Flyway/OpenAPI/SSE, Webcam Simulator)
- [x] `v3.0.0` — Security (JWT/RBAC, MQTTS TLS), Device Registry, Unassigned Queue, Multi-Metric IoMT (`iomt/v1`), ESP32-S3 Firmware & `edge-builder` CLI
- [x] **GitHub Releases**: Publish formatted GitHub Release notes for `v1.0.0`, `v2.0.0`, and `v3.0.0` from their existing annotated tags
- [x] **`v4.0.0`**: Hierarchical Cluster/Zone Topology, Storage Architecture Decision & Multi-Cluster Simulation

---

## CI/CD & Deployment Vertical

- [x] **GitHub Actions CI**: Automated workflows for:
  - `HubService` (`./gradlew test` + Docker build check)
  - `web-dashboard` (`npm ci && npm run build && npm test`)
  - `face-inference`, `edge/simulator`, and `edge/builder` (`pytest`)
  - `edge/firmware` native host unit tests (`test_host/`)
- [x] **Production Deployment Profile**: `docker-compose.prod.yml` with TLS termination, secret management, pinned image tags, and backup scripts
- [x] **Container Registry Publishing**: Publish versioned images to GHCR on git tag pushes

---

## Architecture & Scale Vertical (Modules → Clusters → Zones)

- [x] **Architecture Proposal**: Compare PostgreSQL + `pgvector`, TimescaleDB, Apache Cassandra, and ScyllaDB for hierarchical IoMT topology ([docs/proposals/01-hierarchical-topology-and-storage.md](./docs/proposals/01-hierarchical-topology-and-storage.md))
- [x] **Flyway Migration (`V6__hierarchical_topology.sql`)**: Add `parent_id`, `node_type`, and materialized `path` to `cluster`
- [x] **Hierarchical REST API**: Create/list/update/tree endpoints for zones & clusters with recursive rollup queries
- [x] **Multi-Cluster Simulator**: Simulate hospital-scale hierarchies (`site → floor → room → modules`) publishing over `iomt/v1`
- [x] **Optional High-Throughput Time-Series Adapter**: Add opt-in Cassandra/ScyllaDB Spring profile (`app.storage.timeseries=cassandra`) when multi-hospital write rates exceed single-node PostgreSQL/TimescaleDB capacity
- [x] **Dashboard Topology Tree View**: Interactive tree explorer (`Site → Floor → Room → Modules`) in `web-dashboard`

---

## Research & Academic Vertical

- [x] **Reproducible Benchmark Suite**: End-to-end latency, MQTT throughput, and `pgvector` HNSW recall/QPS benchmarks across simulated cluster sizes (10, 100, 1,000+ modules)
- [x] **Draft Paper 1**: Privacy-by-Design Edge Biometric Extraction on Constrained Microcontrollers (ESP32-S3) ([docs/papers/01-privacy-by-design-edge-biometrics.md](./docs/papers/01-privacy-by-design-edge-biometrics.md))
- [x] **Draft Paper 2**: Comparative Storage Evaluation for Hierarchical IoMT Telemetry (PostgreSQL vs. TimescaleDB vs. Cassandra/ScyllaDB) ([docs/papers/02-comparative-storage-hierarchical-iomt.md](./docs/papers/02-comparative-storage-hierarchical-iomt.md))

---

## Proposed

- [ ] **Runtime `*_FILE` Secret Loading**: Update `prod/fog/init-auth.sh` and `HubService` Spring configuration to read mounted Docker secrets from `/run/secrets/*` (`POSTGRES_PASSWORD_FILE`, `JWT_SECRET_FILE`, `MQTT_*_PASS_FILE`) directly without requiring env var fallbacks
- [ ] **Live Cassandra/ScyllaDB Driver Implementation**: Add a concrete `CqlSession`-backed `CassandraMetricStore` (optional Gradle dependency/profile) and Testcontainers ScyllaDB integration test when write rates exceed single-node PostgreSQL/TimescaleDB capacity
- [ ] **Live Benchmark Adapters**: Extend `benchmarks/run_benchmarks.py` with `--mode live` adapters targeting a real MQTT broker (Mosquitto/EMQX), `HubService` HTTP API, and PostgreSQL `pgvector` HNSW index
- [ ] **ESP32-S3 Hardware-in-the-Loop Traces (Paper 1)**: Capture real inference latency, power consumption, heap stability, and `espdl:mfn_s8:v1` vs. `w600k_mbf` cosine-similarity distributions on physical hardware to populate Paper 1's empirical results section
- [ ] **Live Storage Engine Benchmarks (Paper 2)**: Run identical hospital-scale subtree rollup and ingestion workloads against containerized PostgreSQL 17, TimescaleDB, and ScyllaDB instances to populate empirical p95/p99 latency and compression tables in Paper 2
