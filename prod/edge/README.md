# Edge Layer (`prod/edge`)

The edge layer encompasses the physical ESP32-S3 smart scale / IoMT module firmware, the hardware-agnostic Python webcam edge simulator, declarative module manifests, and the interactive `edge-builder` CLI.

## Directory Structure

- **`firmware/`**: Unified ESP-IDF 5.5+ C++17 firmware targeting `esp32s3` with HX711 linear calibration, 5-sample median + moving-average filtering, PSRAM RGB565 QVGA camera capture, 100% on-device `esp-dl` MobileFaceNet (`espdl:mfn_s8:v1`), SNTP + MQTT v5 (`smartscale/v1` and `iomt/v1`), direct on-device enrollment, and native Linux C++17 host tests (`test_host/`).
- **`simulator/`**: Python Webcam Edge Client (`smart-scale-sim`) sharing `face-core` (`buffalo_s:w600k_mbf:v1`) with the Face Inference Service, generating `70–90 kg` weigh-ins (plus optional `--protocol iomt` extra metrics and `--tls-ca-cert` MQTTS).
- **`manifests/`**: Declarative YAML module manifests (`home-scale-01.yaml`, `clinic-triage-01.yaml`) and JSON Schema Draft 2020-12 (`schema.json`).
- **`builder/`**: Interactive `edge-builder` CLI for JSON Schema + ESP32-S3 GPIO hardware safety validation, Kconfig/header/NVS artifact generation, and native/Docker `idf.py` build orchestration.
- **`polysolve.py`** & **`polynomial_fit.png`**: Load-cell characterization and curve-fitting analysis script.

## Quick Verification

```bash
# ESP32-S3 portable C++17 unit tests
cmake -S prod/edge/firmware/test_host -B /tmp/smartscale-fw-tests && cmake --build /tmp/smartscale-fw-tests && ctest --test-dir /tmp/smartscale-fw-tests --output-on-failure

# Interactive module manifest validation & tests
uv run --directory prod/edge/builder pytest -v
uv run --directory prod/edge/builder edge-builder validate ../manifests/home-scale-01.yaml

# Python webcam edge simulator tests
uv run --directory prod/edge/simulator pytest -v
```
