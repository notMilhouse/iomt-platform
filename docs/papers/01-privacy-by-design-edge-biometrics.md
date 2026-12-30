# Privacy-by-Design Edge Biometric Extraction on Constrained Microcontrollers (ESP32-S3)

**Status:** Draft (v1.0)  
**Target Venue:** IEEE / ACM IoT, Edge Computing, or Privacy-Enhancing Technologies Workshop  
**Repository:** `iomt-platform`  
**Related Specifications:** [`docs/specs/09-esp32-s3-firmware.md`](../specs/09-esp32-s3-firmware.md), [`docs/specs/04-face-inference-service.md`](../specs/04-face-inference-service.md), [`docs/specs/07-security-and-auth.md`](../specs/07-security-and-auth.md)

---

## Abstract

Internet of Medical Things (IoMT) devices increasingly rely on biometric identification to associate physiological measurements—such as body weight, heart rate, or blood pressure—with the correct patient profile in shared clinical or domestic environments. Conventional architectures stream raw facial images to fog or cloud servers for recognition, creating severe privacy exposure, expanded breach surfaces, and regulatory compliance burdens (e.g., GDPR, HIPAA, LGPD). This paper presents a privacy-by-design edge biometric extraction architecture implemented on a constrained ESP32-S3 microcontroller (8 MB Octal PSRAM, 8–16 MB Flash) with **zero raw-image transmission and zero persistent image storage**. Camera frames are captured into volatile PSRAM, processed locally via a quantized two-stage detector (`MSR` + `MNP`) and MobileFaceNet (`mfn_s8_v1`) under `esp-dl`, converted into a 512-dimensional L2-normalized embedding vector, and immediately freed. We detail the firmware architecture, flash partitioning, memory-safety invariants, cross-environment vector-space parity mechanisms, and transport/tenant-isolation controls that allow drop-in compatibility with a self-hosted PostgreSQL/`pgvector` hub (`HubService`).

---

## 1. Introduction

Shared-use IoMT terminals—such as connected scales in households, clinics, or assisted-living facilities—must disambiguate which user generated a given measurement without introducing burdensome manual authentication steps. Facial recognition provides low-friction identification, yet uploading raw camera frames over local or wide-area networks introduces three fundamental risks:

1. **Biometric Data Leakage:** Raw images allow reconstruction of identity, demographics, expression, and background context, far exceeding the data-minimization requirement for profile matching.
2. **Bandwidth and Infrastructure Cost:** Streaming RGB/JPEG frames per event increases network load and requires dedicated GPU or x86_64 edge inference servers per site.
3. **Compliance Complexity:** Persisting raw biometric media in logs, object stores, or caches complicates retention policies and breach notification obligations.

We address these challenges by moving feature extraction entirely onto the sensor node. Our system enforces a strict **privacy invariant**: *no raw image bytes ever leave the microcontroller's volatile PSRAM, nor are they written to internal Flash, NVS, or SD storage.*

### Contributions

- A concrete, reproducible **ESP-IDF 5.5+ C/C++ firmware architecture** running full face detection, 5-point landmark alignment, and MobileFaceNet embedding extraction on an ESP32-S3.
- A **dual-path vector-space parity strategy** reconciling quantized on-device embeddings (`espdl:mfn_s8:v1`) with server-side ONNX enrollment (`buffalo_s:w600k_mbf:v1`).
- Integration of **deterministic weighing signal processing** (HX711 + 4-cell Wheatstone bridge) with a 6-state FreeRTOS finite state machine (FSM) and MQTT v5 over TLS 1.3 (`MQTTS`).
- A **hardware acceptance criteria matrix** and evaluation plan linking firmware constraints to reproducible platform benchmarks.

---

## 2. Threat Model & Privacy Guarantees

### 2.1 Assets and Adversaries

We consider the following threat actors:
- **Passive Network Observer:** Monitors LAN or WAN traffic between edge modules and the fog broker (Mosquitto/EMQX).
- **Compromised Broker or Log Aggregator:** Inspects retained MQTT payloads, debug logs, or telemetry archives.
- **Physical Device Inspector:** Reads non-volatile Flash (`nvs`, `factory`, `model_*`) after power loss or decommissioning.
- **Cross-Tenant Adversary:** Attempts to correlate biometric embeddings across distinct households or clinical tenants.

### 2.2 Privacy-by-Design Controls

| Layer | Control | Guarantee |
|---|---|---|
| **Volatile Capture** | `CAMERA_FB_IN_PSRAM`, `fb_count = 2`, immediate `esp_camera_fb_return(fb)` | Frame buffers exist only in RAM during the ~0.6–1.1 s inference window. |
| **Data Minimization** | Transmit only L2-normalized 512-d `float` vector + scalar telemetry | Zero raw pixels transmitted over MQTT or HTTP. |
| **Flash Hygiene** | Partition table contains only `nvs`, `phy_init`, `factory`, `model_detect`, `model_recog` | No filesystem partition dedicated to image storage; NVS stores only Wi-Fi/MQTT credentials and linear calibration (`tare_offset`, `scale_factor`). |
| **Transport Security** | `mqtts://` port `8883`, TLS 1.3, embedded CA certificate (`ca.crt`) | Protects embeddings and telemetry in transit against eavesdropping and tampering. |
| **Hub Authorization & Isolation** | JWT (`HS256`, 15 min TTL), `HttpOnly; SameSite=Strict` refresh tokens, mandatory `householdId` / `tenantId` scoping | Prevents cross-tenant vector queries and unauthorized device registration. |

---

## 3. System & Firmware Architecture

### 3.1 Hardware Platform and Constraints

The reference edge node targets an ESP32-S3 camera module equipped with:
- **Memory:** 8 MB Octal PSRAM (`CONFIG_SPIRAM=y`, `CONFIG_SPIRAM_MODE_OCT=y`) and 8 MB or 16 MB Flash.
- **Sensing:** 4 × 50 kg half-bridge strain-gauge load cells wired as a 200 kg Wheatstone bridge connected to an HX711 24-bit ADC (`VCC = 3.3 V`, Gain `128`).
- **GPIO Safety:** Avoids Octal PSRAM/Flash-reserved pins (`GPIO 26–37`) and strapping pins (`GPIO 0, 3, 45, 46`). HX711 `DOUT`/`SCK` pins are selected strictly via Kconfig.

### 3.2 Flash Partition Layout

Default 1 MB ESP-IDF partitions cannot accommodate Wi-Fi, camera drivers, and quantized neural networks. The 8 MB Flash layout allocates:

| Partition | Type / SubType | Offset | Size | Purpose |
|---|---|---|---|---|
| `nvs` | `data` / `nvs` | `0x9000` | `24 KB` | Credentials & HX711 calibration |
| `phy_init` | `data` / `phy` | `0xF000` | `4 KB` | RF calibration data |
| `factory` | `app` / `factory` | `0x10000` | `2.5 MB` | ESP-IDF runtime, MQTT v5, HX711, `esp-dl` |
| `model_detect` | `data` / `spiffs` | `0x290000` | `1.5 MB` | Quantized `MSR` + `MNP` detector weights |
| `model_recog` | `data` / `spiffs` | `0x410000` | `~3.9 MB` | Quantized `mfn_s8_v1` MobileFaceNet weights |

### 3.3 Software Component Decomposition

Following the platform's modular boundary principles, the firmware (`prod/edge/firmware/`) separates sensing, inference, networking, and control flow:
- **`scale_sensor`:** 10 Hz HX711 sampling, 5-sample rolling median filter feeding a 5-sample moving average, NVS-backed 2-point linear calibration, and startup auto-tare.
- **`face_embedder`:** QVGA (`320×240`) `PIXFORMAT_RGB565` capture (`CAMERA_GRAB_LATEST`), `esp-dl` detection + landmark alignment + feature extraction, L2 normalization, and guaranteed buffer release on all code paths.
- **`net_mqtt`:** Wi-Fi station manager with exponential backoff (`1 s -> 30 s`), SNTP UTC clock synchronization, MQTT v5 client with Last Will and Testament (`status: "offline"`), and `cJSON` payload serialization.
- **`fsm`:** 6-state weigh-in state machine (`IDLE -> MEASURING -> STABILIZED -> ...`) with hysteresis (`< 0.50 kg` for `2.0 s` reset guard) and up to 3 face-capture retries on server-reported `retryAllowed: true` failures.

---

## 4. On-Device Biometric Extraction Pipeline

### 4.1 Extraction Stages

1. **Frame Capture:** Captures a single `320×240` RGB565 frame into PSRAM.
2. **Two-Stage Detection:** Executes `HumanFaceDetect` (`MSR` + `MNP`) in PSRAM (`~150–250 ms`), selecting the largest face with confidence `>= 0.60`, bounding box `>= 48×48 px`, and 5 facial landmarks.
3. **Alignment & Feature Extraction:** Runs `HumanFaceFeat` (`mfn_s8_v1`, int8-quantized MobileFaceNet) on the landmark-aligned crop (`~400–800 ms`), producing a 512-element float vector.
4. **L2 Normalization & Immediate Free:** Normalizes the vector to unit length ($\mathbf{v} / \|\mathbf{v}\|_2$) for cosine-distance matching in `pgvector`, then immediately invokes `esp_camera_fb_return(fb)`.
5. **Version Tagging:** Stamps every payload with `modelVersion = "espdl:mfn_s8:v1"`.

### 4.2 Vector-Space Parity Across Heterogeneous Nodes

In `iomt-platform`, dashboard photo uploads are processed by `face-inference` (FastAPI + ONNX Runtime running InsightFace `buffalo_s:w600k_mbf:v1`), whereas physical ESP32-S3 nodes run quantized `espdl:mfn_s8:v1`. Because distinct checkpoints or quantization schemes yield incompatible embedding spaces, `profile_embedding.model_version` prevents silent cross-model matching. Two parity strategies are supported:

1. **Matching Server ONNX Checkpoint:** Load the exact unquantized MobileFaceNet checkpoint corresponding to `esp-dl`'s `mfn_s8_v1` (with identical `112×112` RGB alignment and preprocessing) inside `face-inference`.
2. **Direct On-Device Enrollment:** Trigger enrollment via hardware button or MQTT command (`smartscale/v1/devices/{deviceId}/enroll/start`) to capture 3–5 embeddings directly on the ESP32-S3, ensuring exact hardware-quantization parity without server-side model duplication.

---

## 5. Signal Processing & Measurement Stability

To avoid triggering unnecessary camera captures while a user is stepping onto the scale, biometric extraction is gated by weight stabilization:

$$\text{weight\_kg} = \max\!\left(0,\; \frac{\text{raw\_filtered} - \text{tare\_offset}}{\text{scale\_factor}}\right)$$

- `IDLE -> MEASURING`: Filtered weight exceeds `1.00 kg`.
- `MEASURING -> STABILIZED`: `10` consecutive filtered readings (`~1.0 s` at `10 Hz`) remain within `max - min <= 0.05 kg`.
- `STABILIZED -> IDLE` Reset Guard: Requires `< 0.50 kg` for `2.0 s` after completion to prevent duplicate biometric captures.

---

## 6. Evaluation Targets & Methodology

### 6.1 Hardware Acceptance Criteria

| Metric | Target | Verification Method |
|---|---|---|
| Static Weight Accuracy | `±0.10 kg` across 5, 20, and 60–90 kg loads | Calibrated reference weights vs. logged `weight_kg` |
| Stabilization Time | `< 3.0 s` | Step-on timestamp to `STABILIZED` FSM transition |
| On-Device Face Inference | `< 1.5 s` total | `esp_timer_get_time()` around capture + detect + align + MobileFaceNet |
| End-to-End MQTT Round-Trip | `< 2.5 s` | Weight lock to `measurements/profiled` acknowledgment |
| Memory Stability | Zero heap/PSRAM leaks over 50 cycles | `esp_get_free_heap_size()` before/after 50 weigh-ins |
| Privacy Invariant | 0 raw image bytes on wire or flash | Packet capture (Wireshark/tcpdump) + partition inspection |

### 6.2 Platform-Level Reproducible Benchmarking

End-to-end hub ingestion latency, MQTT topic serialization throughput, and `pgvector` HNSW recall/QPS are evaluated separately using the deterministic harness in `benchmarks/run_benchmarks.py` across simulated cluster sizes (`10`, `100`, `1000` modules). Extending this harness with live hardware-in-the-loop timing traces from physical ESP32-S3 nodes is planned as follow-up work.

---

## 7. Limitations & Future Work

- **Illumination & Pose Sensitivity:** QVGA RGB565 frames under low light reduce landmark accuracy; adaptive LED fill lighting or infrared illumination warrants evaluation.
- **Quantization Drift:** Comparing cosine similarity distributions between `espdl:mfn_s8:v1` and unquantized `w600k_mbf` across diverse demographic subsets remains an open empirical study.
- **Live Hardware-in-the-Loop Traces:** Integrating real ESP32-S3 power consumption (mW per weigh-in cycle), thermal throttling, and latency distributions into the paper's results section requires physical testbed runs.
- **Template Protection:** While raw images never leave the device, embeddings themselves are sensitive biometric data. Future work may explore cancelable biometrics or homomorphic/secure-enclave matching for high-assurance clinical deployments.

---

## 8. Conclusion

By combining `esp-dl` quantized inference on an ESP32-S3 with strict PSRAM-only frame lifecycles, TLS 1.3 MQTT v5 transport, and model-versioned `pgvector` storage, `iomt-platform` demonstrates that practical, low-cost biometric identification on shared IoMT terminals does not require transmitting or storing raw facial images. The architecture provides a reusable blueprint for privacy-by-design edge AI across clinical, assisted-living, and domestic verticals.
