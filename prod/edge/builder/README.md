# `edge-builder` — Interactive IoMT Edge Module Builder CLI

`edge-builder` validates declarative YAML module manifests (`prod/edge/manifests/*.yaml`), enforces ESP32-S3 hardware GPIO safety constraints, generates ESP-IDF firmware configuration artifacts, and orchestrates local or containerized `idf.py` builds.

## Installation

Managed with [`uv`](https://docs.astral.sh/uv/) (Python `>=3.12,<3.14`):

```bash
cd prod/edge/builder
uv sync
```

## Commands

### 1. Validate a Manifest (`validate`)

Validates a YAML manifest against `prod/edge/manifests/schema.json` and runs ESP32-S3 hardware safety checks:

- Rejects Octal PSRAM/Flash reserved pins (`GPIO 26–37`).
- Rejects ESP32-S3 strapping pins (`GPIO 0`, `3`, `45`, `46`) for sensors, buses, and output peripherals.
- Detects duplicate GPIO assignments across sensors, fallback identity buses, and feedback peripherals while permitting shared I2C `(sdaGpio, sclGpio)` buses with distinct `i2cAddress` values.
- Checks every assigned GPIO against the active camera board preset's reserved DVP pins (`freenove_esp32s3_wroom`, `esp32s3_eye`, `xiao_esp32s3_sense`).
- Verifies `mqtts://` matches `tls: true` and `mqtt://` matches `tls: false`.

```bash
uv run edge-builder validate ../manifests/home-scale-01.yaml
```

### 2. Generate Firmware Configuration Artifacts (`configure`)

Validates the manifest and writes three files into `--out` (default: `prod/edge/firmware/generated/<moduleId>/`):

1. `sdkconfig.generated` — ESP-IDF Kconfig overrides (`CONFIG_SCALE_CAMERA_BOARD_*`, `CONFIG_SCALE_HX711_DOUT_GPIO`, `CONFIG_SCALE_HX711_SCK_GPIO`, `CONFIG_SCALE_DEVICE_ID`, `CONFIG_SCALE_CLUSTER_ID`, `CONFIG_SCALE_PROTOCOL_IOMT` / `SMARTSCALE`, `CONFIG_SCALE_BROKER_URI`, `CONFIG_SCALE_ENABLE_TLS`, etc.).
2. `module_config.h` — C/C++ preprocessor header containing cluster/device constants, `MODULE_CAPABILITIES_JSON`, sensor pinouts, stabilization parameters, and feedback pin definitions.
3. `nvs_credentials.csv` — `nvs_partition_gen.py`-compatible CSV template (`scale_net` and `scale_cal` namespaces) populated from `WIFI_SSID`, `WIFI_PASSWORD`, `MQTT_USERNAME`, and `MQTT_PASSWORD` environment variables, or safe placeholder markers when unset.

```bash
uv run edge-builder configure ../manifests/home-scale-01.yaml --out /tmp/scale-config
```

Never commit a populated `nvs_credentials.csv` file containing real network or MQTT credentials to version control.

### 3. Interactive Manifest Wizard (`init`)

Guides you interactively through cluster ID, module ID, ESP32-S3 board preset, MQTT transport/TLS, identity modality, and sensor pins, validating the result before writing YAML:

```bash
uv run edge-builder init --out ../manifests/my-new-module.yaml
```

### 4. Build ESP32-S3 Firmware (`build`)

Runs `configure` and invokes either local `idf.py` or a containerized `espressif/idf:v5.5.1` build:

```bash
# Preview generated files and exact local idf.py command
uv run edge-builder build ../manifests/home-scale-01.yaml --dry-run

# Preview containerized ESP-IDF Docker build command
uv run edge-builder build ../manifests/home-scale-01.yaml --docker --dry-run

# Execute containerized ESP-IDF build
uv run edge-builder build ../manifests/home-scale-01.yaml --docker
```

## Development & Testing

```bash
cd prod/edge/builder
uv run pytest -v
uv run ruff check edge_builder tests
```
