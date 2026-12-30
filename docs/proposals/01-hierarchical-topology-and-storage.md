# Architecture Proposal 01: Hierarchical IoMT Topology & Storage Engine Selection

**Status:** Proposed (`feat/hierarchical-topology` / target `v4.0.0`)  
**Date:** 2026-12-30  
**Scope:** Multi-level spatial/logical grouping (`Module → Cluster → Zone → Site`) and time-series storage evaluation (`PostgreSQL` vs. `TimescaleDB` vs. `Apache Cassandra` vs. `ScyllaDB`)

---

## 1. Problem Statement

In `v3.0.0`, the platform models two flat levels:
- **Cluster** (`cluster` table): a single group of devices (e.g., `home-main`).
- **Module** (`device_module` table): an individual ESP32-S3 kit or virtual simulator attached to one cluster.

Real-world institutional deployments (clinics, hospitals, assisted-living facilities, multi-floor campuses) are inherently **hierarchical**:

```text
Site:      hospital-central              (node_type = SITE)
 └── Building: building-a                (node_type = BUILDING)
      └── Floor: floor-3                 (node_type = FLOOR)
           ├── Room / Cluster: room-301  (node_type = ROOM)
           │    ├── esp32s3-scale-301
           │    └── esp32s3-spo2-301
           └── Room / Cluster: room-302  (node_type = ROOM)
                ├── esp32s3-scale-302
                └── esp32s3-bp-302
```

Meanwhile, a smart home deployment stays trivial: a single root node `home-main` (`node_type = CLUSTER`, `parent_id = NULL`, `path = '/home-main'`).

Two design questions must be answered:
1. **How should we model and name arbitrary-depth topology** without breaking `v3.0.0` clients or `smartscale/v1` / `iomt/v1` topics?
2. **Should we adopt Apache Cassandra or ScyllaDB right now** for storing telemetry from nested clusters?

---

## 2. Naming & Topology Model

To stay intuitive across both smart homes and hospitals:

| Term | `node_type` | Description | Example |
|---|---|---|---|
| **Module** | *(in `device_module`)* | One MCU (ESP32-S3 or simulator) + its attached sensors | `esp32s3-scale-301` |
| **Cluster** | `CLUSTER` / `ROOM` / `WARD` | Leaf/operational group of co-located Modules | `room-301`, `home-main` |
| **Zone** | `FLOOR` / `BUILDING` / `SITE` | Higher-level grouping containing child Zones or Clusters | `floor-3`, `hospital-central` |

Instead of creating separate rigid tables (`site`, `building`, `floor`, `ward`, `room`), we generalize the existing `cluster` table into a **self-referencing tree with a materialized path**:

```sql
ALTER TABLE cluster
    ADD COLUMN parent_id UUID REFERENCES cluster (id) ON DELETE CASCADE,
    ADD COLUMN node_type VARCHAR(32) NOT NULL DEFAULT 'CLUSTER',
    ADD COLUMN path      VARCHAR(512) NOT NULL DEFAULT '/';
```

- **Why Materialized Path + `parent_id`?**
  - `parent_id` enforces referential integrity and makes single-hop parent/child lookups trivial.
  - `path` (e.g., `/hospital-central/building-a/floor-3/room-301`) with a B-tree `varchar_pattern_ops` index turns subtree rollups (`WHERE path LIKE '/hospital-central/floor-3%'`) into a **single index range scan** — no expensive recursive CTE required for reads.
  - Zero breaking changes: existing `home-main` keeps its UUID and slug, receiving `parent_id = NULL`, `node_type = 'CLUSTER'`, `path = '/home-main'`.

---

## 3. Storage Engine Comparison: Does Cassandra / ScyllaDB Make Sense?

### 3.1 Workload Characteristics

| Metric | Smart Home | Single Clinic | Large Hospital | Multi-Hospital SaaS |
|---|---:|---:|---:|---:|
| Modules | 1–5 | 10–50 | 200–2,000 | 10,000+ |
| Avg telemetry / module | ~1/day–1/min | ~1/min | ~1–10/sec | ~1–10/sec |
| Sustained writes/sec | < 0.1 | < 5 | 200–2,000 | 20,000–100,000+ |
| Needs tree rollups & joins? | Yes | Yes | Yes | Yes (metadata) |
| Needs HNSW vector search? | Yes | Yes | Yes | Yes |

### 3.2 Option Matrix

| Criterion | A. PostgreSQL 17 + `pgvector` *(Single Engine)* | B. PostgreSQL 17 + TimescaleDB | C. Polyglot: Postgres + Apache Cassandra | D. Polyglot: Postgres + ScyllaDB |
|---|---|---|---|---|
| **Write throughput (1 node)** | ~5k–15k rows/sec | ~50k–150k rows/sec | ~20k–50k rows/sec/node | ~100k–1M rows/sec/node |
| **Operational complexity** | **Lowest** (1 DB) | Low (1 DB + extension) | High (2 DBs + JVM tuning) | High (2 DBs + shard/CPU pinning) |
| **Idle RAM footprint** | ~100–256 MB | ~256–512 MB | **2–4 GB+ minimum** | **2–4 GB+ minimum** |
| **Subtree rollup queries** | Native SQL (`LIKE` / CTE) | Native SQL + continuous aggregates | Poor (must pre-fan-out write per ancestor!) | Poor (must pre-fan-out write per ancestor!) |
| **HNSW face embeddings** | Native (`pgvector`) | Native (`pgvector`) | Not supported (still need Postgres) | Not supported (still need Postgres) |
| **Multi-region active-active** | Limited (read replicas) | Limited | **Excellent** (tunable quorum) | **Excellent** (low tail latency) |
| **Fit for current stage** | **Best fit (Recommended)** | Best next step (>5k writes/sec) | Premature today | Premature today |

### 3.3 Why Cassandra / ScyllaDB Does *Not* Make Sense Right Now

1. **You cannot drop PostgreSQL anyway.** Auth, RBAC, households, hierarchical topology trees, device registries, unassigned review queues, and `pgvector(512)` HNSW face-embedding searches all require relational integrity and vector indexing. Adding Cassandra/ScyllaDB introduces **polyglot persistence** (dual writes, eventual consistency, two backup pipelines, two schemas).
2. **Hierarchical rollups are a worst-case fit for wide-column stores.** In Cassandra/ScyllaDB, querying "all metrics for `floor-3` in the last 24h" requires either:
   - Fan-out writes to *every ancestor partition* (`room-301`, `floor-3`, `building-a`, `hospital-central`) on every sensor reading, **or**
   - Reading every child room partition separately and aggregating in application memory.
3. **Current and near-term scale sits 100× below PostgreSQL's ceiling.** Even 500 ESP32 modules publishing 1 reading/second is only `500 writes/sec` — comfortably inside a single tuned PostgreSQL 17 instance with zero extra operational burden.

### 3.4 Decision

**Adopt Option A (PostgreSQL 17 + `pgvector` with Materialized Path Hierarchy) as the default and single source of truth for `v4.0.0`**, while preserving hexagonal persistence ports (`HealthMetricRepository`) so the migration path stays explicit:

1. **Now (`v4.0.0`):** Single PostgreSQL 17 engine with `parent_id`, `node_type`, and indexed `path` on `cluster`.
2. **At > 5,000 writes/sec or > 100M metric rows:** Enable **Option B (TimescaleDB)** hypertable + compression policies inside PostgreSQL — zero application architecture change.
3. **At > 50,000 writes/sec or multi-region active-active:** Add **Option D (ScyllaDB)** or **Option C (Cassandra)** via a dedicated Spring profile (`app.storage.timeseries=cassandra`) using the query-first CQL schema already documented in `docs/specs/08-iomt-modules-clusters.md`.

---

## 4. Architecture Diagram

```mermaid
flowchart TD
    subgraph Edge["Edge Layer (Modules)"]
        M1["esp32s3-scale-301"]
        M2["esp32s3-spo2-301"]
        M3["esp32s3-scale-302"]
    end

    subgraph Fog["Fog Layer (Mosquitto MQTT v5)"]
        B["iomt/v1/clusters/{clusterSlug}/modules/{moduleId}/..."]
    end

    subgraph App["Application Layer (HubService)"]
        API["REST API\n/api/clusters/tree\n/api/clusters/{slug}/subtree/devices\n/api/clusters/{slug}/subtree/metrics"]
        SVC["DeviceService & HealthMetricService"]
        PORT["ClusterRepository & HealthMetricRepository"]
    end

    subgraph Storage["Storage Layer"]
        PG["PostgreSQL 17 + pgvector\n(Default: Hierarchy + Auth + Vectors + Metrics)"]
        TS["TimescaleDB\n(Scale Stage 2: Hypertables)"]
        SC["ScyllaDB / Cassandra\n(Scale Stage 3: Opt-in Polyglot Adapter)"]
    end

    M1 & M2 & M3 --> B --> SVC
    API --> SVC --> PORT
    PORT --> PG
    PORT -.-> TS
    PORT -.-> SC
```

---

## 5. Verification Plan

1. **Database Migration (`V6__hierarchical_topology.sql`)**: Verify idempotent backfill of `home-main` (`path = '/home-main'`, `node_type = 'CLUSTER'`, `parent_id = NULL`).
2. **Unit & Integration Tests**:
   - Creating multi-level hierarchies (`SITE → BUILDING → FLOOR → ROOM`).
   - Preventing cyclic parenting and duplicate slugs.
   - Recursive path updates when reparenting a node.
   - Subtree device & metric rollup queries via `path LIKE`.
3. **Multi-Cluster Simulator (`prod/edge/simulator/`)**:
   - Add a `topology-sim` / `--scenario hospital` mode that registers a `SITE → FLOOR → ROOM` tree and emits realistic multi-module `iomt/v1` telemetry.
