# Smart Scale & IoMT Python Edge Client

Virtual edge module for the Smart Scale IoMT Platform. Captures live webcam frames (or local test images), extracts 512-dimensional L2-normalized facial embeddings locally via the shared `face-core` library (`buffalo_s:w600k_mbf:v1`), generates stabilized weight readings and optional multi-sensor IoMT metrics, and communicates with `HubService` over the `smartscale/v1` or `iomt/v1` MQTT v5 contracts (with optional MQTTS/TLS 1.3 encryption).

## Requirements

- Python `>=3.12,<3.14`
- [`uv`](https://docs.astral.sh/uv/)
- Running Mosquitto MQTT broker and `HubService` stack (see root `docker-compose.yml`)

## Installation

```bash
cd prod/edge/simulator
uv sync
```

## Usage

### Interactive Webcam Mode (Default — `smartscale/v1`)

Opens a live OpenCV preview window connected to the host webcam. Press `SPACE` or `ENTER` to trigger a weigh-in cycle; press `Q` (or `Ctrl+C`) to publish an `offline` presence message and exit cleanly.

```bash
uv run smart-scale-sim \
  --broker-host localhost \
  --broker-port 1883 \
  --username sim-webcam-01 \
  --password dev_device_pass \
  --device-id sim-webcam-01
```

### Multi-Metric IoMT Cluster Mode (`iomt/v1`)

Publish cluster-scoped telemetry envelopes with additional health metrics alongside weight (`--extra-metric` is repeatable in `TYPE:VALUE:UNIT` format):

```bash
uv run smart-scale-sim \
  --protocol iomt \
  --cluster-id home-main \
  --device-id sim-webcam-01 \
  --username sim-webcam-01 \
  --password dev_device_pass \
  --weight 78.65 \
  --extra-metric SPO2_PCT:98.5:% \
  --extra-metric TEMP_C:36.6:C \
  --image /path/to/portrait.jpg
```

### Encrypted MQTTS / TLS Mode

After generating local LAN certificates with `./prod/fog/generate-certs.sh` and enabling `MQTT_TLS_ENABLED=true`, connect over TLS on port `8883`:

```bash
uv run smart-scale-sim \
  --broker-host localhost \
  --broker-port 8883 \
  --tls-ca-cert ../../fog/certs/ca.crt \
  --protocol iomt \
  --cluster-id home-main \
  --username sim-webcam-01 \
  --password dev_device_pass \
  --device-id sim-webcam-01
```

### Headless & Automated Verification Mode

Capture a single weigh-in from a local image file without opening a GUI window (exits `0` on `profiled` match, non-zero otherwise):

```bash
uv run smart-scale-sim \
  --image /path/to/portrait.jpg \
  --weight 78.65 \
  --username sim-webcam-01 \
  --password dev_device_pass
```

Capture a single weigh-in from the webcam without a GUI window:

```bash
uv run smart-scale-sim --headless --camera 0
```

## Configuration

Settings can be provided through environment variables, a `.env` file (`--env-file`), or CLI flags (CLI flags take precedence):

| Environment Variable | CLI Flag | Default | Description |
|---|---|---|---|
| `MQTT_HOST` | `--broker-host` | `localhost` | Mosquitto broker hostname |
| `MQTT_PORT` | `--broker-port` | `1883` | Mosquitto broker port (`8883` for MQTTS) |
| `MQTT_USERNAME` / `MQTT_DEVICE_USER` | `--username` | `sim-webcam-01` | Device MQTT username |
| `MQTT_PASSWORD` / `MQTT_DEVICE_PASS` | `--password` | `dev_device_pass` | Device MQTT password |
| `DEVICE_ID` | `--device-id` | `sim-webcam-01` | Edge device / module identifier |
| `PROTOCOL_MODE` / `MQTT_PROTOCOL_MODE` | `--protocol` | `smartscale` | Contract mode: `smartscale` (`smartscale/v1`) or `iomt` (`iomt/v1`) |
| `CLUSTER_ID` | `--cluster-id` | `home-main` | Logical cluster identifier used in `iomt/v1` topics |
| `TLS_CA_CERT` / `MQTT_TLS_CA_CERT` | `--tls-ca-cert` | *(unset)* | Path to CA certificate PEM file for MQTTS/TLS |
| `EXTRA_METRICS` | `--extra-metric` | `[]` | Repeatable `TYPE:VALUE:UNIT` IoMT metrics (e.g. `SPO2_PCT:98.5:%`) |
| `CAMERA_INDEX` | `--camera` | `0` | OpenCV camera index |
| `MIN_WEIGHT_KG` | `--min-weight` | `70.0` | Lower bound for random weight (kg) |
| `MAX_WEIGHT_KG` | `--max-weight` | `90.0` | Upper bound for random weight (kg) |
| `FIXED_WEIGHT_KG` | `--weight` | *(unset)* | Fixed weight in kg (overrides range) |
| `MAX_RETRIES` | `--max-retries` | `3` | Maximum attempts on retryable failures |
| `ACK_TIMEOUT_SECONDS` | `--ack-timeout` | `10.0` | Seconds to wait for hub confirmation |
| `RETRY_DELAY_SECONDS` | `--retry-delay` | `1.0` | Pause between retry frame captures |

## MQTT Topics

### `smartscale/v1` (Default)

- **Publish (QoS 1)**: `smartscale/v1/devices/{deviceId}/measurements/unprofiled`
- **Publish (QoS 1, retained LWT & birth)**: `smartscale/v1/devices/{deviceId}/status`
- **Subscribe (QoS 1)**: `smartscale/v1/devices/{deviceId}/measurements/profiled`
- **Subscribe (QoS 1)**: `smartscale/v1/devices/{deviceId}/measurements/failed`

### `iomt/v1` (`--protocol iomt`)

- **Publish (QoS 1)**: `iomt/v1/clusters/{clusterId}/modules/{deviceId}/telemetry/unprofiled`
- **Publish (QoS 1, retained LWT & birth)**: `iomt/v1/clusters/{clusterId}/modules/{deviceId}/status`
- **Subscribe (QoS 1)**: `iomt/v1/clusters/{clusterId}/modules/{deviceId}/telemetry/profiled`
- **Subscribe (QoS 1)**: `iomt/v1/clusters/{clusterId}/modules/{deviceId}/telemetry/failed`

## Testing & Linting

```bash
uv run pytest -v
uv run ruff check simulator tests
```
