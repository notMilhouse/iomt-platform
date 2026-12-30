# Comparative Storage Evaluation for Hierarchical IoMT Telemetry (PostgreSQL vs. TimescaleDB vs. Cassandra/ScyllaDB)

**Status:** Draft (v1.0)  
**Target Venue:** IEEE / ACM Big Data, IoT, or Systems Engineering Workshop  
**Repository:** `iomt-platform`  
**Related Specifications:** [`docs/proposals/01-hierarchical-topology-and-storage.md`](../proposals/01-hierarchical-topology-and-storage.md), [`docs/specs/02-database-and-storage.md`](../specs/02-database-and-storage.md), [`docs/specs/08-iomt-modules-clusters.md`](../specs/08-iomt-modules-clusters.md), [`docs/specs/11-architecture-standards.md`](../specs/11-architecture-standards.md)

---

## Abstract

Internet of Medical Things (IoMT) deployments naturally organize sensors into multi-level spatial and administrative hierarchies—from individual modules and rooms to floors, buildings, and hospital sites. At the same time, modern IoMT hubs must support heterogeneous workloads: low-latency transactional updates for device registries and RBAC, `pgvector` HNSW similarity search for privacy-by-design biometric matching, and high-frequency time-series ingestion with subtree rollup queries. Engineers frequently reach for wide-column stores (Apache Cassandra or ScyllaDB) prematurely, introducing polyglot persistence overhead without matching actual query patterns. This paper presents a comparative architectural and workload-driven evaluation of four storage topologies implemented or staged inside `iomt-platform`: (1) single-engine PostgreSQL 17 with `pgvector` and materialized-path hierarchy, (2) PostgreSQL 17 with TimescaleDB hypertables, (3) polyglot PostgreSQL + Apache Cassandra, and (4) polyglot PostgreSQL + ScyllaDB. We analyze write amplification, hierarchical subtree rollups, operational complexity, memory footprint, and hexagonal adapter isolation, yielding a staged, threshold-driven storage evolution path from single-home deployments (< 0.1 writes/sec) to multi-hospital SaaS platforms (20,000–100,000+ writes/sec).

---

## 1. Introduction

Unlike flat telemetry pipelines that only query individual device streams by time window, institutional IoMT platforms must answer **both** point-in-time relational queries and **hierarchical aggregation queries**:

- *"Return all SpO₂ and blood-pressure readings across `floor-3` over the last 24 hours, grouped by room."*
- *"Resolve the closest `profile_embedding` within `tenantId` using cosine similarity while enforcing RBAC."*
- *"Reparent `room-301` from `floor-3` to `floor-4` and update all descendant rollups atomically."*

In `iomt-platform` (`v4.0.0`), this tension is modeled through a generalized self-referencing topology tree (`SITE → BUILDING → FLOOR → ROOM/CLUSTER → MODULE`) and a hexagonal persistence boundary (`HealthMetricRepository` and `ClusterRepository`). A recurring architectural question is whether to introduce Apache Cassandra or ScyllaDB immediately for time-series ingestion or remain on a single PostgreSQL 17 engine.

### Contributions

- A **workload taxonomy** spanning four IoMT deployment tiers: Smart Home, Single Clinic, Large Hospital, and Multi-Hospital SaaS.
- A **comparative evaluation matrix** contrasting PostgreSQL 17 + `pgvector`, TimescaleDB, Apache Cassandra, and ScyllaDB across throughput, RAM footprint, subtree rollup efficiency, vector search, and operational complexity.
- An analysis of the **hierarchical rollup penalty** in wide-column stores (write fan-out vs. application-side scatter-gather).
- A **staged, hexagonal migration strategy** (`default` → `timescaledb` → `app.storage.timeseries=cassandra`) that avoids premature polyglot complexity while preserving horizontal scale-out paths.

---

## 2. Hierarchical Data Model & Workload Taxonomy

### 2.1 Materialized-Path Topology Model

Rather than maintaining rigid per-level tables (`site`, `building`, `floor`, `room`), `iomt-platform` generalizes the `cluster` table (`V6__hierarchical_topology.sql`) using a **self-referencing tree with a materialized path**:

```sql
ALTER TABLE cluster
    ADD COLUMN parent_id UUID REFERENCES cluster (id) ON DELETE CASCADE,
    ADD COLUMN node_type VARCHAR(32) NOT NULL DEFAULT 'CLUSTER',
    ADD COLUMN path      VARCHAR(512) NOT NULL DEFAULT '/';
```

- **`parent_id`** enforces referential integrity and supports single-hop parent/child traversal.
- **`path`** (e.g., `/hospital-central/building-a/floor-3/room-301`) indexed with `varchar_pattern_ops` converts arbitrary-depth subtree rollups (`WHERE path LIKE '/hospital-central/floor-3%'`) into a **single B-tree index range scan** without requiring recursive CTEs on hot read paths.
- **Backward compatibility:** Single-household deployments collapse trivially to a root node (`home-main`, `node_type = 'CLUSTER'`, `parent_id = NULL`, `path = '/home-main'`).

### 2.2 Deployment Tiers & Workload Characteristics

| Metric | Smart Home | Single Clinic | Large Hospital | Multi-Hospital SaaS |
|---|---:|---:|---:|---:|
| Modules | 1–5 | 10–50 | 200–2,000 | 10,000+ |
| Avg telemetry / module | ~1/day–1/min | ~1/min | ~1–10/sec | ~1–10/sec |
| Sustained writes/sec | < 0.1 | < 5 | 200–2,000 | 20,000–100,000+ |
| Needs tree rollups & joins? | Yes | Yes | Yes | Yes (metadata) |
| Needs HNSW vector search? | Yes | Yes | Yes | Yes |

---

## 3. Comparative Storage Engine Evaluation

### 3.1 Candidate Topologies

We evaluate four architectures against the repository's core standards (`docs/specs/11-architecture-standards.md`), emphasizing **self-hosted first**, **tenant isolation**, and **swappable persistence ports**:

| Criterion | A. PostgreSQL 17 + `pgvector` *(Single Engine)* | B. PostgreSQL 17 + TimescaleDB | C. Polyglot: Postgres + Apache Cassandra | D. Polyglot: Postgres + ScyllaDB |
|---|---|---|---|---|
| **Write throughput (1 node)** | ~5k–15k rows/sec | ~50k–150k rows/sec | ~20k–50k rows/sec/node | ~100k–1M rows/sec/node |
| **Operational complexity** | **Lowest** (1 DB) | Low (1 DB + extension) | High (2 DBs + JVM tuning) | High (2 DBs + shard/CPU pinning) |
| **Idle RAM footprint** | ~100–256 MB | ~256–512 MB | **2–4 GB+ minimum** | **2–4 GB+ minimum** |
| **Subtree rollup queries** | Native SQL (`LIKE` / CTE) | Native SQL + continuous aggregates | Poor (write fan-out per ancestor) | Poor (write fan-out per ancestor) |
| **HNSW face embeddings** | Native (`pgvector`) | Native (`pgvector`) | Not supported (requires Postgres) | Not supported (requires Postgres) |
| **Multi-region active-active** | Limited (read replicas) | Limited | **Excellent** (tunable quorum) | **Excellent** (low tail latency) |
| **Recommended stage** | Stage 1 (`v4.0.0` default) | Stage 2 (> 5k writes/sec) | Stage 3 (opt-in polyglot) | Stage 3 (opt-in polyglot) |

### 3.2 The Polyglot Persistence Penalty

Even when Cassandra or ScyllaDB is selected for telemetry, **PostgreSQL cannot be removed**. Authentication, RBAC, tenant isolation (`householdId` / `tenantId`), hierarchical topology trees, device registries, unassigned review queues, and `pgvector(512)` HNSW biometric searches all rely on relational integrity and approximate nearest-neighbor indexing. Introducing a wide-column store therefore creates **dual-database operations**:
- Dual backup and restore pipelines.
- Eventual consistency windows between topology mutations and telemetry partitions.
- Increased minimum memory footprint (~2–4 GB+ idle RAM for JVM/Cassandra or Seastar/ScyllaDB shard pinning vs. ~100–256 MB for PostgreSQL 17).

### 3.3 The Hierarchical Rollup Problem in Wide-Column Stores

Wide-column stores excel at partition-key lookups (`(module_id, bucket)` ordered by `recorded_at DESC`). However, querying *"all telemetry under `floor-3` in the last 24 hours"* introduces a fundamental design trade-off:

1. **Write-Time Fan-Out:** Duplicate every incoming sensor reading into separate partitions for every ancestor node (`room-301`, `floor-3`, `building-a`, `hospital-central`). For a tree of depth $d$, this causes **$d \times$ write amplification** and complicates node reparenting (historical partitions become stale).
2. **Read-Time Scatter-Gather:** Query PostgreSQL for all descendant `module_id` or `room` identifiers under `floor-3`, issue $N$ parallel CQL range queries, and merge/aggregate results in application memory. Tail latency scales with the worst-performing shard and number of leaf clusters.

By contrast, PostgreSQL 17 + TimescaleDB executes subtree rollups natively in SQL via indexed `path LIKE` joins, with TimescaleDB adding automated chunking, columnar compression, and continuous aggregates at higher write rates.

---

## 4. Staged Architecture & Hexagonal Port Design

```mermaid
flowchart LR
    API["REST / MQTT Adapters"] --> SVC["Application Services\n(HealthMetricService)"]
    SVC --> PORT["Domain Port\n(HealthMetricRepository)"]
    PORT --> PG["Stage 1: PostgreSQL 17 + pgvector\n(< 5,000 writes/sec)"]
    PORT -.-> TS["Stage 2: TimescaleDB Hypertables\n(5k–50k writes/sec, >100M rows)"]
    PORT -.-> SC["Stage 3: ScyllaDB / Cassandra\n(app.storage.timeseries=cassandra)"]
```

To prevent vendor lock-in while avoiding premature infrastructure complexity, `iomt-platform` enforces strict **Hexagonal Architecture** (`domain/` contains zero Spring/JPA/CQL imports):

1. **Stage 1 (Default — `v4.0.0`):** Single PostgreSQL 17 instance with `pgvector` and materialized-path `cluster` hierarchy. Serves smart homes, clinics, and single hospitals (up to ~5,000 writes/sec) with minimal operational overhead.
2. **Stage 2 (Scale-Up):** Enable TimescaleDB hypertables, compression policies, and continuous aggregates inside PostgreSQL once ingestion exceeds ~5,000 writes/sec or telemetry exceeds ~100M rows. Zero changes to `domain/` or `application/`.
3. **Stage 3 (Scale-Out):** Activate the opt-in Spring profile (`app.storage.timeseries=cassandra`) backed by a `CqlSession` adapter for Apache Cassandra or ScyllaDB when multi-hospital write rates exceed ~50,000 writes/sec or multi-region active-active replication is required.

---

## 5. Evaluation Methodology & Reproducibility

The platform's deterministic benchmark harness (`benchmarks/run_benchmarks.py`) establishes baseline metrics across simulated cluster sizes (`10`, `100`, `1000` modules):
- **End-to-End Ingestion Latency:** `min`, `max`, `mean`, `p50`, `p95`, `p99` (ms) for `iomt/v1` encode → parse → validate cycles.
- **MQTT Throughput:** `messages_per_sec` and `bytes_per_sec` for topic routing and payload serialization.
- **Biometric Vector Search:** `recall@k`, `qps`, and `ef_search` for cosine-similarity HNSW candidate retrieval.

To populate empirical cross-engine comparison tables in a camera-ready revision, follow-up work will run identical synthetic hospital-scale workloads (`site → floor → room → module`) against live containerized instances of PostgreSQL 17, TimescaleDB, and ScyllaDB, recording p95/p99 ingest latency, disk amplification (bytes/row after compression), and subtree rollup query time across 1M, 10M, and 100M rows.

---

## 6. Limitations & Future Work

- **Empirical Live-Container Benchmarks:** Current figures reflect architectural bounds and single-node sizing profiles. Executing reproducible `--mode live` benchmarks against containerized PostgreSQL 17, TimescaleDB, and ScyllaDB instances is queued under `## Proposed`.
- **Concrete `CqlSession` Adapter:** The `app.storage.timeseries=cassandra` profile currently provides the hexagonal adapter boundary and profile wiring; a production `CqlSession`-backed `CassandraMetricStore` with Testcontainers ScyllaDB integration tests remains follow-up work.
- **Continuous Aggregates vs. Materialized Rollups:** Evaluating staleness windows and refresh overhead for TimescaleDB continuous aggregates under bursty clinical alert traffic warrants dedicated testing.

---

## 7. Conclusion

For hierarchical IoMT telemetry platforms that simultaneously require relational topology management, tenant isolation, and `pgvector` biometric search, **PostgreSQL 17 + `pgvector` with materialized paths** is the optimal default architecture—eliminating polyglot complexity while comfortably serving up to single-hospital scale (~5,000 writes/sec). TimescaleDB provides a frictionless Stage 2 upgrade for higher ingestion and retention efficiency, while hexagonal persistence ports preserve a clean Stage 3 escape hatch to ScyllaDB or Apache Cassandra only when multi-hospital write rates or active-active geographic distribution genuinely justify the operational cost.
