# Smart Scale ESP32-S3 Unified Edge Firmware

Unified ESP-IDF 5.5+ C++17 firmware targeting **ESP32-S3** with HX711 linear load-cell weighing and **100% on-device facial biometric embedding extraction** via `esp-dl` (quantized MobileFaceNet `espdl:mfn_s8:v1`).

## Hardware Requirements

- **MCU**: ESP32-S3 camera board with **8 MB Octal PSRAM** and **8 MB or 16 MB Flash** (supported presets: Freenove ESP32-S3-WROOM-CAM, ESP32-S3-EYE, Seeed XIAO ESP32S3 Sense, or Custom).
- **Weighing Hardware**: 4 × 50 kg half-bridge strain-gauge load cells wired as a full 200 kg Wheatstone bridge → HX711 24-bit ADC (`VCC = 3.3V`, `GND = GND`, Channel A Gain 128).
- **Optional Feedback**: Status LED, piezo buzzer, and tactile calibration/enrollment button.

### ESP32-S3 GPIO Safety Rules

| GPIO Range | Status | Notes |
|---|---|---|
| `GPIO 26–37` | **Reserved** | Octal PSRAM & Flash — never assign to peripherals |
| `GPIO 0, 3, 45, 46` | **Strapping** | Avoid for sensors/outputs |
| Camera DVP Bus | **Board-specific** | Defined in `components/face_embedder/include/camera_pins.hpp` |
| `GPIO 1, 2` | **Recommended HX711** | Default `DOUT=1`, `SCK=2` (configurable via Kconfig / `edge-builder`) |

### Wheatstone Bridge Bench Checklist

1. Measure resistance across `E+ ↔ E-` and `A+ ↔ A-` with a multimeter (expect ~`1.0 kΩ` for standard 1 kΩ half-bridge cells).
2. Press each of the 4 corners individually while watching serial output and confirm raw ADC counts shift in the **same direction** on every corner.

## Project Layout

```text
prod/edge/firmware/
├── CMakeLists.txt
├── partitions.csv                  # 8 MB Flash table (nvs, phy_init, factory, model_detect, model_recog)
├── sdkconfig.defaults              # esp32s3, 8 MB Flash, Octal PSRAM, MQTT v5
├── main/
│   ├── Kconfig.projbuild           # Board preset, HX711 GPIOs, Wi-Fi/MQTT, SNTP, feedback pins
│   ├── idf_component.yml           # hx711, esp32-camera, human_face_detect, human_face_recognition
│   ├── fsm.hpp / fsm.cpp           # Portable 6-state weigh-in FSM + enrollment mode
│   └── app_main.cpp                # FreeRTOS entry point + serial calibration console
├── components/
│   ├── scale_sensor/               # Linear calibration, 5-sample median + moving avg, stability detector, HX711 + NVS
│   ├── face_embedder/              # PSRAM RGB565 QVGA capture + esp-dl HumanFaceDetect & HumanFaceFeat (512-d L2 norm)
│   └── net_mqtt/                   # Wi-Fi backoff, SNTP UTC clock, MQTT v5 + LWT, smartscale/v1 & iomt/v1 codec
└── test_host/                      # Native Linux C++17 unit tests (CMake + CTest)
```

## Build & Flash

### Using `edge-builder` (Recommended)

```bash
uv run --directory prod/edge/builder edge-builder validate ../manifests/home-scale-01.yaml
uv run --directory prod/edge/builder edge-builder build ../manifests/home-scale-01.yaml --docker
```

### Direct ESP-IDF Build

```bash
cd prod/edge/firmware
idf.py set-target esp32s3
idf.py menuconfig   # Select camera board preset, HX711 pins, Wi-Fi/MQTT settings
idf.py build flash monitor
```

## Serial Console Commands

Once connected over serial (`idf.py monitor`):

- `tare` — Zeroes the scale and persists `tare_offset` into NVS (`scale_cal`).
- `cal <weight_kg>` — Runs 2-point span calibration against a known reference mass (e.g., `cal 75.0`) and persists `scale_factor` into NVS.
- `enroll <profile_uuid>` — Captures 3 on-device `espdl:mfn_s8:v1` embeddings directly from the ESP32-S3 camera and publishes them to `HubService`.
- `status` — Prints calibration parameters, current filtered weight, Wi-Fi/MQTT state, and free heap/PSRAM.

## Host C++ Unit Tests (No Hardware Required)

The portable signal-processing, L2 normalization, protocol codec, and 6-state FSM modules compile and test natively on Linux:

```bash
cmake -S prod/edge/firmware/test_host -B /tmp/smartscale-fw-tests
cmake --build /tmp/smartscale-fw-tests
ctest --test-dir /tmp/smartscale-fw-tests --output-on-failure
```
