# Automation Rules & Enterprise Governance Specification

## 1. Automation Rules API (`/api/automation`)

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/automation/rules` | List rules for the authenticated household (optional `?metricType=`) |
| `POST` | `/api/automation/rules` | Create a threshold rule (`GT`, `GTE`, `LT`, `LTE`, `EQ`) scoped to household or `clusterSlug` |
| `DELETE` | `/api/automation/rules/{id}` | Delete a rule |
| `POST` | `/api/automation/evaluate` | Dry-run evaluate active rules against a reading |

Supported action types: `ALERT`, `MQTT_COMMAND`, `WEBHOOK`. Every rule respects `cooldownSeconds` to prevent alert storms.

## 2. Audit Log API (`/api/governance`)

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/governance/audit-logs` | Query append-only audit trail (`action`, `resourceType`, `from`, `to`, `limit`) |

Every administrative mutation (`CREATE`, `UPDATE`, `DELETE`) on automation rules is automatically recorded in `audit_log`.
