# ESP32-S3 Physical Edge Firmware Specification (Option A: On-Device Inference)

## 1. Architecture & Design Objective

The physical edge node (`prod/edge/firmware/`) is a single unified **ESP-IDF 5.5+ C/C++ project** targeting **ESP32-S3** with **100% on-device biometric extraction**.

Design constraints:
- **Zero raw-image transmission**: Camera frames are captured into PSRAM, processed on-device by `esp-dl` to extract a 512-dimensional L2-normalized embedding, and freed immediately.
- **Low hardware BOM**: Runs completely on a single ESP32-S3-CAM module + HX711 + 4 strain-gauge load cells (no dedicated edge PC or GPU required per scale).
- **Drop-in protocol compatibility**: Emits the exact `smartscale/v1` MQTT v5 contract already validated by `HubService` and the Web Dashboard.

---

## 2. Hardware Requirements & Pin Allocation

### 2.1 Minimum Hardware Spec
- **MCU Board**: ESP32-S3 camera module with **8 MB Octal PSRAM** and **8 MB or 16 MB Flash** (e.g., Freenove ESP32-S3-WROOM-CAM, ESP32-S3-EYE, or Seeed XIAO ESP32S3 Sense).
- **Weighing Hardware**: 4 × 50 kg half-bridge strain-gauge load cells wired as a full 200 kg Wheatstone bridge → HX711 24-bit ADC module (`VCC = 3.3V`, `GND = GND`, Gain = `128` on Channel A for maximum sensitivity).
- **Optional Feedback**: Status LED (or onboard RGB LED) + piezo buzzer for audible weigh-in lock / match / retry prompts + tactile button for calibration/enrollment trigger.

### 2.2 GPIO Safety Rules (ESP32-S3)
- **Reserved by Octal PSRAM/Flash (DO NOT USE)**: `GPIO 26–37`.
- **Strapping Pins (AVOID for HX711)**: `GPIO 0`, `GPIO 3`, `GPIO 45`, `GPIO 46`.
- **Reserved by Camera DVP Bus**: Determined by selected `CONFIG_SCALE_CAMERA_BOARD` Kconfig profile (typically ~14 GPIOs).
- **HX711 Pins**: Configured strictly via Kconfig (`CONFIG_SCALE_HX711_DOUT_GPIO`, `CONFIG_SCALE_HX711_SCK_GPIO`) using verified free GPIOs (e.g., `GPIO 1` and `GPIO 2` on Freenove ESP32-S3-WROOM, or `GPIO 43`/`GPIO 44` if UART0 is freed via USB-Serial-JTAG).

### 2.3 Wheatstone Bridge Bench Verification Checklist
Before flashing calibration code, verify the physical 4-cell bridge with a multimeter:
1. Measure resistance across `E+` ↔ `E-` and `A+` ↔ `A-`: both should read approximately `1.0 kΩ` (for standard 1 kΩ half-bridge cells).
2. Confirm with HX711 raw serial logger that pressing on **each of the 4 corners individually** shifts raw ADC counts in the **same direction** (if one corner shifts in the opposite direction, swap that cell's white/black bridge leads).

---

## 3. Flash Partition Table (`partitions.csv`)

Default 1 MB ESP-IDF partitions cannot hold Wi-Fi + Camera + `esp-dl` quantized models. For an 8 MB Flash ESP32-S3:

```csv
# Name,       Type, SubType, Offset,   Size,     Flags
nvs,          data, nvs,     0x9000,   0x6000,
phy_init,     data, phy,     0xf000,   0x1000,
factory,      app,  factory, 0x10000,  0x280000,
model_detect, data, spiffs,  0x290000, 0x180000,
model_recog,  data, spiffs,  0x410000, 0x3E0000,
```
- `factory` (`2.5 MB`): ESP-IDF runtime, Wi-Fi/MQTT, camera driver, HX711 driver, `esp-dl` runtime.
- `model_detect` (`1.5 MB`) + `model_recog` (`~3.9 MB`): Flash-mapped quantized detection and MobileFaceNet weights loaded via `esp-dl` partition/rodata loader.
- `nvs` (`24 KB`): Stores Wi-Fi credentials, MQTT credentials, and HX711 linear calibration parameters (`tare_offset`, `scale_factor`).

---

## 4. Firmware Component Architecture

```text
prod/edge/firmware/
├── CMakeLists.txt
├── partitions.csv
├── sdkconfig.defaults              # CONFIG_ESPTOOLPY_FLASHSIZE_8MB, CONFIG_SPIRAM=y, CONFIG_SPIRAM_MODE_OCT=y, CONFIG_MQTT_PROTOCOL_5=y
├── main/
│   ├── CMakeLists.txt
│   ├── Kconfig.projbuild           # Board preset, HX711 GPIOs, Wi-Fi/MQTT defaults, SNTP server
│   ├── idf_component.yml           # esp-idf-lib/hx711, espressif/esp32-camera, espressif/human_face_detect, espressif/human_face_recognition
│   ├── app_main.cpp                # extern "C" void app_main() — FreeRTOS task orchestration
│   └── fsm.cpp / fsm.hpp           # 6-state edge weigh-in FSM
└── components/
    ├── scale_sensor/               # HX711 driver wrapper, median + moving avg filter, NVS linear calibration, stability detector
    ├── face_embedder/              # PSRAM camera init/capture + esp-dl HumanFaceDetect + HumanFaceFeat (512-d L2-norm float)
    └── net_mqtt/                   # Wi-Fi station manager, SNTP UTC clock sync, MQTT v5 client, LWT & cJSON serialization
```

---

## 5. Weighing Signal Processing & Linear Calibration (`scale_sensor`)

### 5.1 Linear Physical Model
$$\text{weight\_kg} = \max\!\left(0,\; \frac{\text{raw\_filtered} - \text{tare\_offset}}{\text{scale\_factor}}\right)$$
- Computed in `double` precision and rounded to 2 decimal places (`0.01 kg`).
- `tare_offset` (`int32_t`) and `scale_factor` (`double`, counts per kg) are stored in NVS namespace `"scale_cal"`.

### 5.2 Calibration & Auto-Tare Procedure
1. **Startup Auto-Tare**: On boot, collect 20 samples over 2 seconds. If standard deviation is below noise threshold, update runtime zero offset to compensate for temperature drift.
2. **2-Point Calibration Routine** (triggered via serial command or calibration button):
   - Step 1 (Zero): Empty scale → average 30 samples → store `tare_offset`.
   - Step 2 (Span): Place known reference mass `M_ref` (recommended **20–80 kg**, e.g., calibrated weights or verified body weight) → average 30 samples → compute `scale_factor = (raw_loaded - tare_offset) / M_ref` → commit to NVS.

### 5.3 Filtering & Stabilization Window
- Sampling cadence: `10 Hz` (100 ms interval; HX711 default rate). Non-spinning `vTaskDelay(pdMS_TO_TICKS(100))` on read error.
- **Spike Rejection**: 5-sample rolling median filter feeds a 5-sample moving average.
- **State Thresholds**:
  - `IDLE -> MEASURING`: filtered weight exceeds `1.00 kg`.
  - `MEASURING -> STABILIZED`: 10 consecutive filtered readings (`~1.0 s`) remain within `max - min <= 0.05 kg`.
  - `STABILIZED -> IDLE` reset guard: after a weigh-in completes, require weight `< 0.50 kg` for `2.0 s` before accepting the next weigh-in (prevents duplicate triggers while standing on the scale).

---

## 6. On-Device Face Embedding Pipeline (`face_embedder`)

### 6.1 Camera Capture
- Format: `PIXFORMAT_RGB565` at `FRAMESIZE_QVGA` (`320×240`) with `fb_location = CAMERA_FB_IN_PSRAM`, `fb_count = 2`, `grab_mode = CAMERA_GRAB_LATEST` (ensures fresh frame rather than stale buffered frame).
- Always check `if (fb == nullptr)` before reading `fb->buf`, and always call `esp_camera_fb_return(fb)` in every code path.

### 6.2 `esp-dl` Inference Pipeline (C++)
1. Run `HumanFaceDetect` (`MSR` + `MNP` 2-stage detector) on the QVGA RGB565 frame in PSRAM (~150–250 ms).
2. Select the largest detected face meeting `score >= 0.60` and `bbox >= 48×48` px, with 5 facial landmarks.
3. Run `HumanFaceFeat` (`mfn_s8_v1` quantized MobileFaceNet) on the landmark-aligned crop (~400–800 ms) producing a `512`-element `float` vector.
4. L2-normalize the vector (`v / ||v||_2`) and free the camera frame buffer immediately.
5. Tag the payload with `modelVersion = "espdl:mfn_s8:v1"`.

### 6.3 Vector Parity with Profile Enrollment (Critical Requirement)
Because `esp-dl`'s `mfn_s8_v1` vector space differs from InsightFace `buffalo_s:w600k_mbf:v1`, Phase 6 supports two clean parity mechanisms (both compatible with `profile_embedding.model_version`):
1. **Matching Server ONNX Checkpoint**: Export/load the exact unquantized MobileFaceNet ONNX checkpoint corresponding to `esp-dl`'s `mfn_s8_v1` (with identical `112×112` alignment and RGB preprocessing) inside `face-inference` so web-uploaded photos match ESP32-S3 embeddings directly.
2. **Direct Scale Enrollment Mode**: Press the module's enrollment button (or trigger an enrollment command via MQTT `smartscale/v1/devices/{deviceId}/enroll/start`) to capture 3–5 embeddings directly on the ESP32-S3 and publish them to `HubService` for a selected profile—guaranteeing **exact bit-for-bit hardware-quantization parity**.

---

## 7. Networking, SNTP & MQTT FSM (`net_mqtt` + `fsm`)

- **Wi-Fi**: Station mode with credentials in Kconfig/NVS and exponential reconnect backoff (`1s -> 30s`).
- **SNTP**: Sync UTC clock (`pool.ntp.org`) immediately on `IP_EVENT_STA_GOT_IP`; format `measuredAt` via `gmtime_r` + `strftime("%Y-%m-%dT%H:%M:%SZ")`.
- **MQTT v5**: `esp_mqtt_client` with `MQTT_PROTOCOL_V_5`, `disable_auto_reconnect = false`, username/password from NVS/Kconfig, LWT (`status: "offline"`, retained), birth (`status: "online"`, retained), and `cJSON` serialization matching [01-orchestration-and-contracts.md](./01-orchestration-and-contracts.md).
- **FSM Behavior**: Executes the exact 6-state loop defined in [06-fog-and-edge-layer.md](./06-fog-and-edge-layer.md), retrying face capture up to 3 times on `measurements/failed` (`retryAllowed: true`) with LED/buzzer feedback.

---

## 8. Hardware Acceptance Criteria

| Check | Target |
|---|---|
| Static Weight Accuracy | Within `±0.10 kg` (`±100 g`) across 5 kg, 20 kg, and 60–90 kg reference loads |
| Stabilization Time | `< 3.0 s` from stepping on scale to locked weight |
| On-Device Face Inference Time | `< 1.5 s` total (capture + detect + align + MobileFaceNet) on ESP32-S3 |
| End-to-End MQTT Round-Trip | `< 2.5 s` from weight lock to `measurements/profiled` ack |
| Memory Stability | Zero heap/PSRAM leaks across 50 consecutive weigh-in cycles (`esp_get_free_heap_size()` stable) |
| Privacy Invariant | Zero raw image bytes transmitted over network or written to flash/SD |
