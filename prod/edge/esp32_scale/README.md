# ESP32-S3 Smart Scale Edge Firmware (`esp32_scale`)

ESP-IDF C++17 firmware for an ESP32-S3-based biometric smart scale combining HX711 load-cell acquisition, on-device `esp-dl` facial feature extraction, and MQTT v5 communication with the fog layer.

## Architecture

### Components

- **`components/scale_sensor/`**:
  - `scale_filter.hpp/cpp`: Portable two-point linear calibration (`double`), 5-sample rolling median + 5-sample moving average filter, 10-sample `±0.05 kg` stability detector, and unload reset guard.
  - `scale_sensor.hpp/cpp`: ESP-IDF HX711 driver (Channel A, Gain 128), startup auto-tare, and NVS calibration persistence (`scale_cal`).
- **`components/face_embedder/`**:
  - `camera_pins.hpp`: DVP camera pinouts for Freenove ESP32-S3-WROOM, ESP32-S3-EYE, Seeed Studio XIAO ESP32S3 Sense, and custom Kconfig mappings, keeping GPIOs outside the Octal PSRAM range (26–37).
  - `face_embedder.hpp/cpp`: Portable L2 normalization and primary face selection, plus PSRAM RGB565 QVGA camera capture (RAII frame buffer guard) and `esp-dl` `HumanFaceDetect` + `HumanFaceFeat` 512-d embedding extraction.
- **`components/net_mqtt/`**:
  - `protocol_codec.hpp/cpp`: Portable exception-free JSON codec for the three MQTT topics.
  - `net_mqtt.hpp/cpp`: Wi-Fi station manager with exponential backoff (1 s → 30 s), SNTP UTC ISO-8601 synchronization, optional NVS credential overrides (`net_cfg`), and persistent MQTT v5 client with correlation-matched acknowledgements.
- **`main/`**:
  - `fsm.hpp/cpp`: Portable 6-state weigh-in finite state machine:
    `IdleState -> WeightMeasuringState -> WeightStabilizedState -> FaceDetectionState -> FaceFeatureExtractionState -> MeasurementCastState`
    with up to 3 bounded retries on `MeasurementFailedUnprofiled` (`retryAllowed: true`) or capture/timeout errors.
  - `app_main.cpp`: FreeRTOS task wiring (10 Hz weigh-in loop + UART calibration/diagnostics console) and LED/buzzer feedback.

## MQTT v5 Contract

| Direction | Topic | JSON Payload |
| --- | --- | --- |
| Publish (QoS 1) | `MeasurementTakenUnprofiled` | `{ correlationId, weightKg, measuredAt, embedding: float[512] }` |
| Subscribe (QoS 1) | `MeasurementRegisteredProfiled` | `{ correlationId, profileId, profileName, measurementId, weightKg, cosineDistance }` |
| Subscribe (QoS 1) | `MeasurementFailedUnprofiled` | `{ correlationId, reason, bestDistance?, retryAllowed }` |

## Building & Flashing (ESP-IDF >= 5.5)

```bash
cd prod/edge/esp32_scale
idf.py set-target esp32s3
idf.py menuconfig   # Configure camera board preset, HX711 GPIOs, Wi-Fi, and MQTT broker URI
idf.py build
idf.py -p /dev/ttyACM0 flash monitor
```

### UART Calibration Console

Connect via `idf.py monitor` and use:

- `status` — display FSM state, calibration factors, network status, UTC time, and heap/PSRAM free memory
- `tare` — capture empty-scale zero offset and commit to NVS
- `cal <kg>` — capture span calibration with a known reference mass (e.g. `cal 10.0`) and commit to NVS
- `reset_cal` — erase stored calibration from NVS
- `reboot` — restart the MCU

## Native Host Unit Tests

The portable filter, face utilities, JSON codec, and 6-state FSM compile natively on Linux with C++17 and `-Wall -Wextra -Werror`:

```bash
cmake -S prod/edge/esp32_scale/test_host -B /tmp/v1-esp32-tests
cmake --build /tmp/v1-esp32-tests
ctest --test-dir /tmp/v1-esp32-tests --output-on-failure
```
