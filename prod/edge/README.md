# Edge Layer (`prod/edge`)

The edge layer runs on an ESP32-S3 microcontroller equipped with an HX711 24-bit load-cell amplifier and an OV2640 DVP camera module, performing weight acquisition, on-device facial feature extraction (`esp-dl`), and MQTT v5 telemetry exchange with the fog broker.

## Directory Structure

- **`esp32_scale/`**: Unified ESP-IDF C++17 firmware project (`project(esp32_scale)`) including:
  - `components/scale_sensor/` — HX711 driver, NVS calibration storage, median + moving-average filtering, and weight stability detection
  - `components/face_embedder/` — PSRAM RGB565 QVGA camera capture, board pinout presets, and 512-d L2-normalized `esp-dl` embedding extraction
  - `components/net_mqtt/` — Wi-Fi backoff, SNTP UTC timestamps, MQTT v5 client, and JSON codec for `MeasurementTakenUnprofiled`, `MeasurementRegisteredProfiled`, and `MeasurementFailedUnprofiled`
  - `main/` — 6-state weigh-in FSM (`IdleState -> WeightMeasuringState -> WeightStabilizedState -> FaceDetectionState -> FaceFeatureExtractionState -> MeasurementCastState`) and FreeRTOS entry point
  - `test_host/` — Native Linux C++17 unit test suite (`ctest`)
- **`polysolve.py`** & **`polynomial_fit.png`**: Load-cell characterization and curve-fitting analysis script and generated calibration plot.

## Quick Verification (Host Tests)

```bash
cmake -S prod/edge/esp32_scale/test_host -B /tmp/v1-esp32-tests
cmake --build /tmp/v1-esp32-tests
ctest --test-dir /tmp/v1-esp32-tests --output-on-failure
```

See [esp32_scale/README.md](esp32_scale/README.md) for ESP-IDF build, configuration, and UART calibration instructions.
