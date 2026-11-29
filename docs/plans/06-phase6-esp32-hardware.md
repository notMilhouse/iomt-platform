# Phase 6 Plan: Physical Edge Hardware Rebuild (ESP32-S3)

**Reference Specs**: [01-orchestration-and-contracts.md](../specs/01-orchestration-and-contracts.md), [06-fog-and-edge-layer.md](../specs/06-fog-and-edge-layer.md), [09-esp32-s3-firmware.md](../specs/09-esp32-s3-firmware.md)

## Objective

Build a single, clean, production-grade ESP-IDF 5.5+ firmware project (`prod/edge/firmware/`) for the physical ESP32-S3 smart scale prototype (load cells + HX711 + camera) that plugs directly into the `smartscale/v1` MQTT contract verified in Phases 1–4.

---

## Task Checklist

### 6.1 Unified ESP-IDF Project Structure (`prod/edge/firmware/`)
- [ ] **T6.1.1**: Create a single clean ESP-IDF 5.5+ project targeting `esp32s3` with PSRAM enabled (`CONFIG_SPIRAM=y`), MQTT v5 enabled (`CONFIG_MQTT_PROTOCOL_5=y`), and proper partition table sizing for camera/ML buffers.
- [ ] **T6.1.2**: Define `main/Kconfig.projbuild` for all board- and deployment-specific settings: HX711 pins (`DOUT`, `SCK`), Wi-Fi SSID/password (or NVS provisioning), MQTT broker URI, device ID, MQTT username/password, and SNTP server.
- [ ] **T6.1.3**: Consolidate hardware experiments into the unified `prod/edge/firmware/` workspace.

### 6.2 Load Cell Signal Processing & Linear Calibration Module (`components/scale_sensor/`)
- [ ] **T6.2.1**: Integrate `esp-idf-lib/hx711` wired strictly to Kconfig GPIO symbols with clean error handling and non-spinning backoff on read timeout.
- [ ] **T6.2.2**: Implement linear calibration model `weight_kg = (filtered_raw - tare_offset) / scale_factor` with NVS persistence (`nvs_flash`) for `tare_offset` and `scale_factor`.
- [ ] **T6.2.3**: Implement interactive serial/button 2-point calibration routine (zero-load tare + known reference mass) and automatic startup auto-tare when scale is unloaded.
- [ ] **T6.2.4**: Implement rolling median filter (spike rejection) + moving average and weight stabilization detector (`IDLE` → `MEASURING` > `1.0 kg` → `STABILIZED` when 10 consecutive readings stay within `±0.05 kg`), clamped to non-negative `0.01 kg` precision.

### 6.3 Camera Capture & Biometric Extraction Module (`components/face_capture/`)
- [ ] **T6.3.1**: Configure `espressif/esp32-camera` using exact ESP32-S3-CAM board pinout, PSRAM frame buffers, and strict null-check guard on `esp_camera_fb_get()` before buffer access.
- [ ] **T6.3.2**: Implement **100% on-device face detection and embedding extraction** (`esp-dl` `human_face_detect` + `human_face_recognition` quantized MobileFaceNet in C++) with a custom `partitions.csv` (factory app + model partition), ensuring raw facial frames never leave the microcontroller.
- [ ] **T6.3.3**: Establish exact embedding space parity between on-device `esp-dl` inference and profile enrollment (by aligning `face-inference` to the corresponding MobileFaceNet ONNX weights and/or adding an on-device module enrollment mode tagged with `modelVersion = "espdl:mfn_s8:v1"`).

### 6.4 Networking, SNTP & MQTT FSM (`main/`)
- [ ] **T6.4.1**: Implement Wi-Fi station manager with exponential reconnect backoff and SNTP UTC synchronization (`esp_sntp`) producing ISO-8601 `measuredAt` timestamps.
- [ ] **T6.4.2**: Implement persistent MQTT v5 client with credentials, auto-reconnect, LWT (`smartscale/v1/devices/{deviceId}/status`), subscription to `measurements/profiled` and `measurements/failed`, and `cJSON` payload serialization.
- [ ] **T6.4.3**: Wire the full 6-state FSM (`IDLE` → `MEASURING` → `STABILIZED` → `CAPTURING_FACE` → `EXTRACTING_EMBEDDING` → `AWAITING_ACK` with retry up to 3 attempts) and optional LED/buzzer feedback for weighing, match success, retry, and failure.

### 6.5 Bench Calibration & End-to-End Hardware Validation
- [ ] **T6.5.1**: Validate weight accuracy across multiple reference masses (e.g., 5 kg, 20 kg, 60–90 kg) targeting within `±0.10 kg` (`±100 g`).
- [ ] **T6.5.2**: Run end-to-end physical weigh-ins across multiple lighting conditions and verify live appearance in `HubService` and the Web Dashboard identically to the Python simulator.

---

## Exit Criteria

- `idf.py build` compiles cleanly for `esp32s3` with zero warnings in project code.
- Calibrated scale measures reference weights within `±100 g` with stable lock-on time `< 3 s`.
- Physical ESP32-S3 scale publishes `smartscale/v1` events to Mosquitto and updates the Web Dashboard live with zero changes required to `HubService` or the frontend.
