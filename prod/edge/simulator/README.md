# Smart Scale Python Webcam Edge Client

Virtual edge scale node for the Smart Scale IoT Platform. Captures live webcam frames (or local test images), extracts 512-dimensional L2-normalized facial embeddings locally via the shared `face-core` library (`buffalo_s:w600k_mbf:v1`), generates stabilized weight readings, and communicates with `HubService` over the `smartscale/v1` MQTT v5 contract.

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

### Interactive Webcam Mode (Default)

Opens a live OpenCV preview window connected to the host webcam. Press `SPACE` or `ENTER` to trigger a weigh-in cycle; press `Q` (or `Ctrl+C`) to publish an `offline` presence message and exit cleanly.

```bash
uv run smart-scale-sim \
  --broker-host localhost \
  --broker-port 1883 \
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
| `MQTT_PORT` | `--broker-port` | `1883` | Mosquitto broker port |
| `MQTT_USERNAME` / `MQTT_DEVICE_USER` | `--username` | `sim-webcam-01` | Device MQTT username |
| `MQTT_PASSWORD` / `MQTT_DEVICE_PASS` | `--password` | `dev_device_pass` | Device MQTT password |
| `DEVICE_ID` | `--device-id` | `sim-webcam-01` | Edge device identifier |
| `CAMERA_INDEX` | `--camera` | `0` | OpenCV camera index |
| `MIN_WEIGHT_KG` | `--min-weight` | `70.0` | Lower bound for random weight (kg) |
| `MAX_WEIGHT_KG` | `--max-weight` | `90.0` | Upper bound for random weight (kg) |
| `FIXED_WEIGHT_KG` | `--weight` | *(unset)* | Fixed weight in kg (overrides range) |
| `MAX_RETRIES` | `--max-retries` | `3` | Maximum attempts on retryable failures |
| `ACK_TIMEOUT_SECONDS` | `--ack-timeout` | `10.0` | Seconds to wait for hub confirmation |
| `RETRY_DELAY_SECONDS` | `--retry-delay` | `1.0` | Pause between retry frame captures |

## MQTT Topics (`smartscale/v1`)

- **Publish (QoS 1)**: `smartscale/v1/devices/{deviceId}/measurements/unprofiled`
- **Publish (QoS 1, retained LWT & birth)**: `smartscale/v1/devices/{deviceId}/status`
- **Subscribe (QoS 1)**: `smartscale/v1/devices/{deviceId}/measurements/profiled`
- **Subscribe (QoS 1)**: `smartscale/v1/devices/{deviceId}/measurements/failed`

## Testing & Linting

```bash
uv run pytest -v
uv run ruff check simulator tests
```
