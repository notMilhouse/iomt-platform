# Fog & Edge Layer Specification

## 1. Fog Layer — Eclipse Mosquitto Broker

### 1.1 Configuration (`prod/fog/mosquitto.conf`)
- **Image**: `eclipse-mosquitto:2.0` running on the unified `smart_scale_net` Docker network.
- **Listeners**:
  - Port `1883`: Standard MQTT TCP (MQTT v5 & v3.1.1).
  - Optional port `8883`: MQTTS (TLS) enabled in Phase 5.
- **Authentication & Authorization**:
  - `allow_anonymous false`
  - `password_file /mosquitto/config/passwd` (generated via `mosquitto_passwd` from `.env` or provisioning script; never committed with production credentials).
  - `acl_file /mosquitto/config/acl.conf` enforcing least-privilege topic access:
    - `hub-service` user: read `smartscale/v1/devices/+/measurements/unprofiled`, `smartscale/v1/devices/+/status`; write `smartscale/v1/devices/+/measurements/profiled`, `smartscale/v1/devices/+/measurements/failed`.
    - Device users (e.g., `sim-webcam-01`, `esp32-scale-01`): read/write strictly scoped to `smartscale/v1/devices/%u/#` (using Mosquitto `%u` username pattern substitution).
- **Logging & Persistence**:
  - `log_dest stdout` (delegating log rotation to Docker logging driver).
  - `log_type error`, `log_type warning`, `log_type notice`, and `connection_messages true` (concise operational logging).
  - `persistence true` stored in a named Docker volume (`mosquitto_data`), keeping the repo working tree clean.
- **Healthcheck**: `mosquitto_sub -h localhost -p 1883 -u $MQTT_HEALTH_USER -P $MQTT_HEALTH_PASS -t '$SYS/broker/uptime' -C 1 -W 3`.

---

## 2. Hardware-Agnostic Edge FSM Contract

Every edge client—whether the Python Webcam Simulator or physical ESP32-S3 hardware—implements the same 6-state Finite State Machine:

```mermaid
stateDiagram-v2
    [*] --> IDLE
    IDLE --> MEASURING : Trigger (weight > threshold or manual trigger)
    MEASURING --> STABILIZED : Weight stable within ±0.05 kg over window
    STABILIZED --> CAPTURING_FACE : Acquire camera frame
    CAPTURING_FACE --> EXTRACTING_EMBEDDING : Face detected
    CAPTURING_FACE --> IDLE : Capture cancelled / max capture timeouts
    EXTRACTING_EMBEDDING --> AWAITING_ACK : Publish unprofiled MQTT event
    AWAITING_ACK --> IDLE : measurements/profiled received (success feedback)
    AWAITING_ACK --> CAPTURING_FACE : measurements/failed (retryAllowed=true & attempt < 3)
    AWAITING_ACK --> IDLE : measurements/failed (final) or ack timeout (10s)
```

### Required Edge Guarantees
1. **Weight Unit**: Always `weightKg` rounded to 2 decimal places (`kg`).
2. **Timestamp**: Always UTC ISO-8601 (`measuredAt`) synchronized via host clock (simulator) or SNTP (ESP32-S3).
3. **Correlation & Retry**: Every weigh-in session generates a fresh UUID `correlationId` reused across retries (`attempt = 1..3`) with a configurable `ackTimeoutSeconds = 10`.
4. **Presence**: Configures MQTT Last Will & Testament (`status: "offline"`) on `smartscale/v1/devices/{deviceId}/status` and publishes `status: "online"` (retained) upon connect.

---

## 3. Virtual Edge Client — Python Webcam Simulator (`prod/edge/simulator/`)

The Python Webcam Edge Client exercises the **real** biometric and MQTT pipeline on a developer machine without requiring physical scale hardware.

### 3.1 Tech Stack & Packaging
- **Python 3.12+** managed with `uv` (`pyproject.toml`).
- **Dependencies**: `face-core` (local editable/path dependency shared with `prod/app/inference/`), `opencv-python`, `paho-mqtt>=2.1`, `pydantic-settings`, `rich` (clean CLI output).

### 3.2 Operating Modes
1. **Interactive Live Preview Mode (Default)**:
   - Opens host webcam (`--camera 0`) with an OpenCV preview window displaying live face bounding box detection status and instructions.
   - Pressing **`SPACE`** (or **`ENTER`**) triggers a weigh-in cycle:
     1. Generates a simulated stabilized weight uniformly sampled in **`[70.00, 90.00] kg`** (rounded to 2 decimals; configurable via `--min-weight`, `--max-weight`, or fixed `--weight 78.50`).
     2. Captures the current webcam frame, runs `FaceExtractor` (`face-core`) locally to obtain the 512-d `buffalo_s:w600k_mbf:v1` embedding (never saves raw images).
     3. Publishes `smartscale/v1/devices/{deviceId}/measurements/unprofiled` (QoS 1) to Mosquitto.
     4. Waits up to `10s` for `measurements/profiled` or `measurements/failed`:
        - On `profiled`: displays matched profile name, weight, cosine distance, and end-to-end latency in both CLI and preview overlay.
        - On `failed` with `retryAllowed=true` and `attempt < 3`: waits briefly (`1s`), captures a fresh webcam frame, re-extracts the embedding, and re-publishes with incremented `attempt`.
   - Pressing **`Q`** disconnects gracefully (publishing `status: "offline"`) and exits.
2. **Headless / CLI Mode (`--headless` or `--image path/to/face.jpg`)**:
   - Captures a single frame from the webcam (or reads a test image file) without opening a GUI window—ideal for automated smoke tests, SSH sessions, and CI/CD end-to-end verification.

### 3.3 Configuration (Env / CLI Flags)
| Variable | CLI Flag | Default | Description |
|---|---|---|---|
| `MQTT_HOST` | `--broker-host` | `localhost` | Mosquitto hostname |
| `MQTT_PORT` | `--broker-port` | `1883` | Mosquitto port |
| `MQTT_USERNAME` | `--username` | `sim-webcam-01` | Device MQTT username |
| `MQTT_PASSWORD` | `--password` | *(required)* | Device MQTT password |
| `DEVICE_ID` | `--device-id` | `sim-webcam-01` | Matches MQTT username ACL |
| `CAMERA_INDEX` | `--camera` | `0` | OpenCV camera index |
| `MIN_WEIGHT_KG` | `--min-weight` | `70.0` | Simulated weight lower bound |
| `MAX_WEIGHT_KG` | `--max-weight` | `90.0` | Simulated weight upper bound |
| `MAX_RETRIES` | `--max-retries` | `3` | Retry attempts on `NO_PROFILE_MATCH` |

---

## 4. Physical Edge Hardware Target — ESP32-S3 Firmware (Final Phase)

The physical edge implementation (`prod/edge/firmware/`) is structured as a single unified **ESP-IDF 5.5+ project targeting `esp32s3`** that plugs directly into the exact MQTT contract above:

### 4.1 Hardware Wiring & Configuration
- **MCU**: ESP32-S3-CAM module with PSRAM enabled (`CONFIG_SPIRAM=y`).
- **Weighing Subsystem**: 4 half-bridge strain-gauge load cells wired as a full Wheatstone bridge → HX711 amplifier → configurable Kconfig GPIOs (`CONFIG_SCALE_DOUT_GPIO`, `CONFIG_SCALE_SCK_GPIO`).
- **Camera Subsystem**: Onboard OV2640/OV3660 configured with PSRAM frame buffers and strict null-check error handling on `esp_camera_fb_get()`.

### 4.2 Signal Processing & Linear Calibration
- **Physical Model**: Load cells are linear transducers:
  $$\text{weight\_kg} = \frac{\text{raw\_filtered} - \text{tare\_offset}}{\text{scale\_factor}}$$
- **Calibration Flow**: Guided 2-point calibration routine (empty zero tare + known reference mass, e.g., 5–10 kg or known body weight) persisted in ESP32 NVS flash, plus automatic startup tare when unloaded.
- **Filtering & Stabilization**: Rolling median filter (rejects ADC spikes) + moving average. Transitions `IDLE → MEASURING` above `1.0 kg`, and `MEASURING → STABILIZED` when 10 consecutive readings fall within `±0.05 kg`.

### 4.3 Network, Time & Biometric Pipeline
- **Wi-Fi & Credentials**: Configured via Kconfig/NVS provisioning (no hardcoded SSIDs or passwords in source).
- **Time Sync**: ESP-IDF SNTP (`esp_sntp`) sets system UTC clock on Wi-Fi connect before accepting weigh-ins.
- **MQTT Client**: Persistent MQTT v5 client with auto-reconnect, LWT presence, and `smartscale/v1` JSON messages.
- **On-Device Biometric Extraction (Primary Architecture)**: Runs quantized MobileFaceNet (`esp-dl` `human_face_detect` + `human_face_recognition`) strictly on the ESP32-S3 so raw biometric frames never leave the microcontroller and hardware BOM cost stays minimal. Vectors are tagged with their exact `modelVersion` (e.g., `espdl:mfn_s8:v1`), achieving vector parity either by running the matching ONNX checkpoint in `face-inference` or by supporting direct module-side enrollment.

### 4.4 Long-Term Modular & Cluster Evolution
- **Sensor & Identity Abstraction**: Each ESP32 kit operates as a composable **Module** combining pluggable identity providers (`face_embedding`, `fingerprint`, `rfid`, etc.) and telemetry sensors (`weight_kg`, `spo2_pct`, `temp_c`, etc.).
- **Cluster Scaling**: Modules register under logical **Clusters** (`iomt/v1/clusters/{clusterId}/modules/{moduleId}/...`), enabling multi-station deployments across homes, hospitals, or factories.
- **Dynamic Module Configuration & Build**: Declarative module manifests (`module-manifest.yaml`) drive ESP-IDF `Kconfig` component composition, interactive build/flash workflows, and future OTA provisioning.
