# Declarative IoMT Edge Module Manifests

This directory stores declarative YAML manifests and their JSON Schema (`schema.json`) describing composable IoMT edge modules across home, clinic, and multi-cluster deployments.

## Purpose

Instead of hand-editing C preprocessor flags or `sdkconfig` options for every hardware variant, each edge module is defined once as a validated manifest specifying:

- **Cluster & Module Topology**: `clusterId` and `moduleId` (mapped directly onto `iomt/v1/clusters/{clusterId}/modules/{moduleId}/...` MQTT topics).
- **Target Board**: `targetBoard` selecting MCU target (`esp32s3`), Octal PSRAM/Flash partition tables, and reserved GPIO guardrails.
- **Transport**: MQTT protocol (`mqtt5` / `mqtt311`), contract namespace (`iomt/v1` / `smartscale/v1`), TLS 1.3 toggle, broker URI, and CA certificate reference.
- **Identity Modality**: Primary assertion modality (`face_embedding`, `fingerprint_template`, `rfid_badge`, or `manual_pin`), inference/driver engine, and optional fallback modality (e.g., RFID badge fallback on a clinical triage kiosk).
- **Sensors**: Ordered list of physical sensor drivers (`hx711_scale`, `max30102_spo2`, `mlx90614_temp`, etc.) with bus/GPIO assignments, sampling rates, and emitted `health_metric` types.
- **Local Feedback**: Optional status LED, piezo buzzer, and calibration/enrollment button GPIOs.

## Included Manifests

| File | Cluster | Identity | Sensors |
|---|---|---|---|
| `home-scale-01.yaml` | `home-main` | `face_embedding` (`esp_dl_mobilefacenet`) | `hx711_scale` (`WEIGHT_KG`) |
| `clinic-triage-01.yaml` | `clinic-triage-a` | `face_embedding` + `rfid_badge` fallback (`rc522_spi_rfid`) | `hx711_scale` (`WEIGHT_KG`), `max30102_spo2` (`SPO2_PCT`, `HEART_RATE_BPM`), `mlx90614_temp` (`TEMP_C`) |

## Schema Validation

Validate manifests against `schema.json` using any Draft 2020-12 JSON Schema validator (for example `check-jsonschema` or Python `jsonschema`):

```bash
check-jsonschema --schemafile prod/edge/manifests/schema.json \
  prod/edge/manifests/home-scale-01.yaml \
  prod/edge/manifests/clinic-triage-01.yaml
```

## Planned `edge-builder` Workflow

The companion `edge-builder` CLI consumes a validated manifest to automate ESP-IDF firmware builds and device provisioning without storing credentials in source control:

1. **Validate**: Checks the manifest against `schema.json` and verifies ESP32-S3 GPIO safety rules (no conflicts with Octal PSRAM `GPIO 26–37`, camera DVP pins, or strapping pins).
2. **Generate**: Emits `sdkconfig.defaults` and `module_config.h` enabling only the ESP-IDF components required by the declared `identity` and `sensors`.
3. **Build**: Runs `idf.py set-target esp32s3 && idf.py build` with the board-matched flash partition table (`partitions.csv`).
4. **Provision & Flash**: Generates an encrypted or isolated NVS partition (`nvs_partition_gen.py`) containing Wi-Fi SSID/password, MQTT username/password, and CA certificate, then flashes firmware and NVS cleanly via `idf.py flash`.
