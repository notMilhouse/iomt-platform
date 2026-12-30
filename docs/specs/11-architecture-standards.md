# Architecture & Engineering Standards Blueprint

This specification defines the canonical architectural standards for `iomt-platform` so both human engineers and AI agents can recover full context quickly and extend the system consistently.

---

## 1. Core Architectural Principles

1. **Hexagonal Architecture (Ports & Adapters):**
   - `domain/` — Pure Kotlin business models, value objects, invariants, and repository/event **ports** (zero Spring/JPA/MQTT imports).
   - `application/` — Use-case orchestration services and DTOs; depends only on `domain/`.
   - `infrastructure/` — REST controllers, MQTT adapters, JPA entities/repositories, security filters, and metrics.
2. **Domain-Driven Design (DDD):**
   - Explicit bounded contexts: `auth`, `device` (topology & modules), `metric`, `measurement`, `embedding`, `unassigned`, `sdui`, `governance`, `automation`.
   - Enforce invariants inside domain constructors/factories (`init { require(...) }`).
   - Tenant isolation (`householdId` / future `tenantId`) is mandatory on every query and mutation.
3. **Vertical-Agnostic Core:**
   - Never hardcode hospital-, factory-, or farm-specific logic into `HubService` or firmware.
   - Express vertical differences declaratively via:
     - Topology trees (`SITE → ... → CLUSTER`)
     - Module YAML manifests (`prod/edge/manifests/`)
     - SDUI layout specs (`docs/specs/10-sdui-contract.md`)
     - Automation rule definitions
     - FDE vertical bundles (`bundles/`)
4. **Self-Hosted First, Cloud-Ready:**
   - All runtime services run locally via Docker Compose with zero mandatory external cloud dependencies.
   - Persistence ports remain swappable so PostgreSQL + `pgvector` (default) can later scale to TimescaleDB or ScyllaDB/Cassandra without modifying `domain/` or `application/`.
5. **Agent & Spec Conventions:**
   - Every new bounded context ships with: Flyway migration (`V{n}__*.sql`), pure `domain/` model + port, `application/` service, `infrastructure/` adapter/controller, unit test, and a spec file under `docs/specs/`.
   - Work in isolated feature branches (`feat/*`, `chore/*`). Never commit secrets or `.env` files.
