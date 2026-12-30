# Vertical Bundles & Packaging Matrix

Each vertical bundle packages the **same core `iomt-platform` binary** with vertical-specific:
- Default **Topology Template** (`SITE → ... → CLUSTER`)
- Pre-validated **Edge Module Manifests** (`prod/edge/manifests/`)
- **SDUI Dashboard Presets** (`docs/specs/10-sdui-contract.md`)
- Default **Automation Rule Packs**
- **Governance & Retention Defaults**

---

## 1. Vertical Bundle Definitions

| Vertical | Bundle ID | Topology Hierarchy Example | Core Metrics | Key Automations | Governance Focus |
|---|---|---|---|---|---|
| **Hospitals & Clinics** *(Primary Wedge)* | `hospital-ward` | `SITE → BUILDING → FLOOR → WARD → ROOM` | `WEIGHT_KG`, `SPO2_PCT`, `BP_SYS_MMHG`, `BP_DIA_MMHG`, `TEMP_C` | Low SpO2 alert, offline device escalation, unassigned reading review | Immutable audit log, strict RBAC, local-first biometric privacy |
| **Factories & Industrial** | `factory-floor` | `SITE → BUILDING → FLOOR → LINE → STATION` | `TEMP_C`, `VIBRATION_RMS`, `POWER_KW`, `HUMIDITY_PCT` | Overheat shutdown/command via MQTT, shift KPI rollups, maintenance alerts | Operator/admin separation, change audit trail, long-term trend retention |
| **Livestock & Agriculture** | `livestock-barn` | `SITE → ZONE → BARN → PEN` | `TEMP_C`, `HUMIDITY_PCT`, `NH3_PPM`, `WEIGHT_KG`, `WATER_L` | Heat-stress fan trigger, low water alert, daily weight-gain tracking | Multi-site visibility, offline resilience, simple mobile-first SDUI |

---

## 2. Commercial Packaging & Pricing Model (Draft)

| Tier | Deployment | Target Customer | Included | Pricing Structure |
|---|---|---|---|---|
| **Starter (Self-Hosted)** | Customer VM / Mini-PC | Small clinic, lab, farm pilot (up to 15 modules) | Core platform, 1 vertical bundle, SDUI presets, community/email support | One-time setup fee + annual license per site |
| **Enterprise (Self-Hosted + FDE)** | Customer on-prem / VPC | Hospitals, mid/large factories, multi-barn farms (15–500+ modules) | Unlimited zones, audit log, automation engine, custom SDUI layouts, FDE onboarding & SLAs | FDE deployment fee + tiered annual per-module/per-site license |
| **Managed Cloud *(Future)*** | Dedicated or multi-tenant SaaS | Multi-site enterprises | Managed TimescaleDB/ScyllaDB option, SSO, automated fleet OTA, 24/7 monitoring | Monthly/annual SaaS subscription per active module + add-ons |

---

## 3. Customization Without Forking

To keep bundles maintainable across many clients:
1. **Never fork `HubService` per client.**
2. Express client differences exclusively through **declarative artifacts**:
   - Topology tree JSON/API seed
   - Module YAML manifests
   - SDUI dashboard layout JSON
   - Automation rule definitions
   - `.env` / `docker-compose.prod.yml` overrides
