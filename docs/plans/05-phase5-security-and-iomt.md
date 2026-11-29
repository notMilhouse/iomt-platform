# Phase 5 Plan: Security Hardening & IoMT Platform Extensibility

**Reference Specs**: [00-system-overview.md](../specs/00-system-overview.md), [01-orchestration-and-contracts.md](../specs/01-orchestration-and-contracts.md), [02-database-and-storage.md](../specs/02-database-and-storage.md), [03-hub-service-api.md](../specs/03-hub-service-api.md), [07-security-and-auth.md](../specs/07-security-and-auth.md), [08-iomt-modules-clusters.md](../specs/08-iomt-modules-clusters.md)

## Objective

Elevate the platform from a local single-household prototype into a secure, extensible **Internet of Medical Things (IoMT)** foundation supporting authenticated multi-user access, encrypted transport, device fleet visibility, unassigned measurement review, and pluggable biometric/health metrics.

---

## Task Checklist

### 5.1 Authentication & Authorization (JWT / Spring Security)
- [ ] **T5.1.1**: Add `spring-boot-starter-security` and JWT support (`app_user` table via Flyway `V2__auth_and_users.sql`, BCrypt password hashing, access + refresh tokens, role-based access `ADMIN` / `MEMBER`).
- [ ] **T5.1.2**: Link profiles to owning household/account scope so users manage their own profiles and measurements securely while admins manage devices and household settings.
- [ ] **T5.1.3**: Add Login / Registration views, auth token storage/refresh interceptor, and protected routes in the Web Dashboard.

### 5.2 Transport Encryption & Broker Hardening
- [ ] **T5.2.1**: Add optional TLS/MQTTS listener (`8883`) to `prod/fog/mosquitto.conf` with local CA / self-signed cert generation script for LAN deployments.
- [ ] **T5.2.2**: Support `ssl://` broker URIs in `HubService` and the Python Webcam Edge Client, plus HTTPS reverse-proxy configuration in nginx.

### 5.3 Device Registry & Operational Observability
- [ ] **T5.3.1**: Add `device` table (`V3__device_registry.sql`: `device_id`, `display_name`, `device_type`, `status`, `last_seen_at`, `firmware_version`) updated automatically from Mosquitto `smartscale/v1/devices/+/status` LWT/birth messages.
- [ ] **T5.3.2**: Add a **Devices** view in the Web Dashboard showing online/offline edge nodes (`sim-webcam-01`, `esp32-scale-01`, etc.), last heartbeat timestamp, and recent weigh-in activity.
- [ ] **T5.3.3**: Export Micrometer/Prometheus metrics from `HubService` (`/actuator/prometheus`) for weigh-in latency, match rate, retry rate, and inference duration.

### 5.4 Unassigned Weigh-In Review Queue
- [ ] **T5.4.1**: Add `unassigned_measurement` table (`V4__unassigned_measurements.sql`) optionally capturing weigh-ins that exhausted edge retries (`NO_PROFILE_MATCH`) with weight, timestamp, device ID, and best distance—without storing raw images.
- [ ] **T5.4.2**: Expose `/api/measurements/unassigned` (`GET`, `POST /{id}/claim`, `DELETE /{id}`) and an **"Unassigned Readings"** banner/panel in the Web Dashboard so household members can claim or discard ambiguous readings.

### 5.5 Multi-Metric IoMT, Module/Cluster Topology & Pluggable Storage
- [ ] **T5.5.1**: Introduce a generalized `health_metric` model (`V5__iomt_metrics.sql`: `metric_type` such as `WEIGHT_KG`, `BMI`, `BODY_FAT_PCT`, `BLOOD_PRESSURE_SYS`, `BLOOD_PRESSURE_DIA`, `BLOOD_GLUCOSE_MG_DL`, `unit`, `value`, `metadata_json`) with backward-compatible `/api/measurements` weight endpoints.
- [ ] **T5.5.2**: Abstract biometric identity assertions by modality (`face_embedding`, `fingerprint`, `rfid`, etc.) and extend the MQTT envelope (`smartscale/v1` → `iomt/v1/clusters/{clusterId}/modules/{moduleId}/...`) so composable ESP32 **Modules** group cleanly into **Clusters** for home, clinical, or industrial deployments.
- [ ] **T5.5.3**: Design a declarative `module-manifest.yaml` and interactive ESP-IDF build/provisioning workflow allowing operators to compose sensor, identity, and transport capabilities per module dynamically.
- [ ] **T5.5.4**: Evaluate and benchmark a pluggable high-throughput time-series persistence adapter (e.g., Apache Cassandra / ScyllaDB behind `MeasurementRepository` port) for large multi-cluster telemetry workloads while keeping domain services storage-agnostic.

---

## Exit Criteria

- Unauthenticated API requests to protected endpoints return `401 Unauthorized`; authenticated flows pass end-to-end.
- Online/offline edge device status updates live via MQTT LWT in the dashboard.
- Unmatched weigh-ins can be safely claimed or dismissed in the UI.
- Platform accepts and visualizes at least one additional IoMT metric type alongside weight.
