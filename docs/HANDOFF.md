# Session Handoff & Context Summary

**Last Updated:** 2026-12-30  
**Active Repository:** `notMilhouse/iomt-platform` (`main` at `15190ec`)

---

## 1. Repository Ecosystem

| Repository | Purpose | Status |
|---|---|---|
| `notMilhouse/bachelor-thesis-writing` | Final Bachelor's paper & proposal (LaTeX, compiled PDFs) | Complete; template/UTF-8/layout bugs fixed |
| `notMilhouse/bachelor-thesis-implementation` | Frozen academic companion code (`v1.0.0` → `v2.0.0` → `v3.0.0`) | Frozen at `v3.0.0` with GitHub Releases published |
| `notMilhouse/iomt-platform` | Active vertical-agnostic, self-hosted (and cloud-ready) IoMT/IIoT platform | Active development on `main` |

---

## 2. Current State of `iomt-platform`

All planned `v4.0.0` roadmap verticals are merged and pushed to `main`:
- **Architecture & Standards:** Hexagonal + DDD blueprint in [docs/specs/11-architecture-standards.md](./specs/11-architecture-standards.md). All target verticals (Healthcare, Industrial, Agriculture/Livestock) are equal declarative bundles — no vertical is hardcoded in the core.
- **Hierarchical Topology:** `V6__hierarchical_topology.sql` (`parent_id`, `node_type`, indexed materialized `path`), `/api/clusters/tree`, subtree device & metric rollup endpoints, interactive **Topology Tree View** in `web-dashboard`, and storage proposal in [docs/proposals/01-hierarchical-topology-and-storage.md](./proposals/01-hierarchical-topology-and-storage.md).
- **SDUI Contract & API:** Backend-only Server-Driven UI layout engine (`V7__sdui_dashboards.sql`, `/api/sdui/layouts`, [docs/specs/10-sdui-contract.md](./specs/10-sdui-contract.md)).
- **Governance & Audit Log:** Append-only `V8__audit_log.sql` & `GET /api/governance/audit-logs`.
- **Automation Rules Engine:** `V9__automation_rules.sql`, pure `RuleEvaluator`, REST API (`/api/automation/rules`, `/api/automation/evaluate`), with automatic audit logging on mutations.
- **Business Strategy & FDE Bundles:** `docs/business/00–02`, vertical bundle manifests (`bundles/*.yaml`), and `bundles/fde-bootstrap.sh`.
- **Docker-Native CI/CD & Simulation:** `prod/edge/simulator/Dockerfile`, `docker-compose.sim.yml`, hardened `docker-compose.prod.yml`, GHCR tag publishing, and GitHub Actions CI.
- **Research & Benchmarks:** Reproducible benchmark suite (`benchmarks/run_benchmarks.py`) + drafts for Paper 1 & Paper 2 under `docs/papers/`.
- **Verified Builds:**
  - `HubService` unit tests (`domain.*`, `application.*` on Java 21): **passing** (`BUILD SUCCESSFUL`).
  - `web-dashboard` (`tsc --noEmit && vite build`): **passing** (`✓ built`).

---

## 3. Autonomous Workflow (Bounded Ralph Loop)

We use a **bounded `ROADMAP.md`-driven loop** via `scripts/ralph_loop.py`:

```bash
python3 scripts/ralph_loop.py --dry-run
python3 scripts/ralph_loop.py --max-iterations 5 --cmd "agy -p {prompt}"
```

- Picks the next unchecked `- [ ]` item from `ROADMAP.md`.
- Follows `docs/specs/11-architecture-standards.md`, runs tests before pushing, and parks new ideas under `## Proposed`.
- For unattended headless runs, prefer scoped `permissions.allow` rules in `~/.gemini/antigravity-cli/settings.json` over `--dangerously-skip-permissions`.

---

## 4. Next Steps & Deferred Items

1. **Runtime `*_FILE` Docker Secret Loading:** Update `prod/fog/init-auth.sh` and `HubService` Spring config to read `/run/secrets/*` (`POSTGRES_PASSWORD_FILE`, `JWT_SECRET_FILE`, `MQTT_*_PASS_FILE`) instead of relying on plaintext env vars.
2. **Audit Logging Coverage:** Wire `AuditLogService` into mutating endpoints in `DeviceController` and `DashboardLayoutController` (already wired in `AutomationController`).
3. **Hardware-in-the-Loop Testing (Deferred):** Purchase extra ESP32-S3 + sensor kits and redo the physical load-cell/scale wiring to run live `edge-builder` flashes and populate Paper 1 empirical results.
4. **Live Benchmarks (Deferred):** Add `--mode live` to `benchmarks/run_benchmarks.py` against real containerized Mosquitto + `HubService` + PostgreSQL/`pgvector`.
5. **No live Cassandra/ScyllaDB yet:** Intentionally deferred; the hexagonal port/profile is in place until write rates actually exceed single-node PostgreSQL/TimescaleDB.
