# Executive Business Strategy — `iomt-platform`

## 1. Vision & Mission

**`iomt-platform`** is a modular, privacy-by-design **Edge → Fog → Application** platform for **distributed, clusterized smart environments** — spanning **hospitals & clinics**, **industrial factories**, and **livestock & agriculture farms**.

Starting from a cost-conscious ESP32-S3 hardware/software foundation, our mission is to make enterprise-grade sensing, automation, and visualization deployable in days rather than quarters — **self-hosted first**, with a clean architectural path to a **managed multi-tenant cloud**.

---

## 2. The Problem

Organizations running physical environments face a painful build-vs-buy gap:
- **Closed vendor suites** lock customers into expensive proprietary hardware and recurring cloud fees, often sending sensitive data off-premise.
- **DIY IoT stacks** (raw MQTT + ad-hoc scripts + custom dashboards) fail under enterprise requirements: security, auditability, multi-site hierarchy, firmware provisioning, and operator usability.
- **One-size-fits-all UIs** cannot serve a hospital nurse, a factory shift supervisor, and a farm operator without expensive frontend rewrites.

---

## 3. Our Strategic Advantage (Moat)

1. **Composable Hardware-to-Cloud Stack:** Declarative YAML module manifests + `edge-builder` CLI turn heterogeneous ESP32-S3 sensor kits into reproducible, pinned, NVS-provisioned fleet nodes.
2. **Privacy-by-Design Edge Intelligence:** Sensitive biometric/raw payloads stay on the MCU; only structured telemetry and embeddings cross the broker.
3. **Hierarchical Multi-Level Topology:** One unified tree (`SITE → BUILDING → FLOOR → WARD/LINE → ROOM/CLUSTER → MODULE`) models a 1-room clinic, a 10-floor hospital, or a multi-barn farm identically.
4. **Server-Driven UI (SDUI):** Dashboards are versioned JSON layout specs served by `HubService`, letting Forward Deployed Engineers (FDEs) customize web and native mobile apps per client without shipping new frontend builds.
5. **Self-Hosted Today, Cloud Tomorrow:** Every component runs inside Docker Compose on customer hardware with zero mandatory external dependencies, while hexagonal ports and tenant/household scoping preserve a direct migration path to managed SaaS.

---

## 4. Evolution Path

```mermaid
flowchart LR
    P1["Phase 1: FDE-Assisted\nSelf-Hosted Bundles\n(Current Focus)"]
    P2["Phase 2: Repeatable\nVertical Kits & Automation\n(Hospitals / Factories / Farms)"]
    P3["Phase 3: Hybrid Edge +\nManaged Control Plane\n(Cloud SaaS Optional)"]

    P1 --> P2 --> P3
```

1. **Phase 1 — Self-Hosted + FDEs (Now):** Deliver turnkey Docker Compose bundles + ESP32-S3 provisioning + SDUI presets deployed on-site by FDEs. Revenue comes from deployment fees + annual support/licensing.
2. **Phase 2 — Bundled Verticals & Automation:** Package pre-validated sensor manifests, rule packs, and compliance/audit defaults per vertical to cut FDE deployment time by 60%+.
3. **Phase 3 — Managed Cloud Option:** Offer a cloud-hosted control plane (centralized fleet telemetry, SSO, TimescaleDB/ScyllaDB multi-region storage) for multi-site enterprises while keeping edge sites resilient offline.

---

## 5. Vertical-Agnostic Positioning

All target environments are treated as **first-class, peer-level vertical bundles** built on the exact same core domain model (`Site → Zone → Cluster → Module`):
- **Healthcare (Hospitals & Clinics):** Multi-room/ward monitoring, local-first biometric privacy, strict auditability, and threshold alerts.
- **Industrial (Factories & Warehouses):** Line/station telemetry (vibration, temperature, power), shift rollups, and MQTT-driven actuator commands.
- **Agriculture & Livestock:** Barn/greenhouse/field cluster rollups (environment, water/feed, weight), offline resilience, and automated ventilation/irrigation triggers.

No single vertical is hardcoded into the core platform; domain differences live strictly in declarative manifests, SDUI presets, and rule packs.
