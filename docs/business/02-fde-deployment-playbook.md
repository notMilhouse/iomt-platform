# Forward Deployed Engineer (FDE) Deployment Playbook

This playbook guides FDEs through deploying a self-hosted `iomt-platform` vertical bundle at a customer site in 5 repeatable phases.

---

## Phase 1: Discovery & Site Survey (Day 1)
- Confirm target vertical bundle: `hospital-ward`, `factory-floor`, or `livestock-barn`.
- Map the customer's physical hierarchy into `SITE → BUILDING → FLOOR/ZONE → ROOM/LINE/BARN`.
- Inventory sensors, power availability, Wi-Fi/LAN coverage, and broker placement.
- Confirm security & governance requirements (TLS certificates, retention period, RBAC roles).

## Phase 2: Self-Hosted Stack Bootstrap (Day 1–2)
1. Provision host (Linux x86_64/arm64, Docker Engine 24+, Docker Compose v2, 4+ GB RAM recommended).
2. Copy and harden environment configuration:
   ```bash
   cp .env.example .env
   # Set strong POSTGRES_PASSWORD, JWT_SECRET, and MQTT credentials
   ```
3. Generate MQTTS TLS certificates via `prod/fog/generate-certs.sh`.
4. Run the FDE bootstrap script for the selected bundle:
   ```bash
   ./bundles/fde-bootstrap.sh --bundle hospital-ward --dry-run
   ./bundles/fde-bootstrap.sh --bundle hospital-ward
   ```
5. Verify health checks (`GET /actuator/health`) and Prometheus endpoint (`GET /actuator/prometheus`).

## Phase 3: Topology & Edge Provisioning (Day 2–3)
- Seed the customer hierarchy via `POST /api/clusters` (or adapt `prod/edge/simulator/simulator/topology_sim.py`).
- Author per-module YAML manifests under `prod/edge/manifests/`.
- Build, flash, and NVS-provision ESP32-S3 modules using `edge-builder`.
- Confirm all modules report `online` via `GET /api/clusters/tree`.

## Phase 4: SDUI & Automation Setup (Day 3–4)
- Load the vertical's default **SDUI Dashboard Layout** via `POST /api/sdui/layouts` and tailor widget titles, metrics, and grid order for the client's operators.
- Configure **Automation Rules** (`POST /api/automation/rules`) for threshold alerts and MQTT actuator commands with appropriate cooldowns.
- Validate end-to-end event flow with a controlled test trigger and verify entries appear in `GET /api/governance/audit-logs`.

## Phase 5: Handoff & Operations (Day 5)
- Deliver client runbook: backup command (`pg_dump`), upgrade procedure, certificate rotation schedule, and escalation contacts.
- Create initial `ADMIN` and `OPERATOR` accounts; verify default/test accounts are removed.
- Schedule 30-day post-deployment review to capture latency/throughput metrics (`topology_bench.py`) and tune SDUI/rules.
