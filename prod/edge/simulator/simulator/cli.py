"""CLI entry point, interactive webcam preview, and headless runner."""

from __future__ import annotations

import argparse
import logging
import sys
import threading
import time
from collections.abc import Sequence
from dataclasses import dataclass
from pathlib import Path

import cv2
import numpy as np
from face_core import FaceExtractor
from rich.console import Console
from rich.panel import Panel
from rich.table import Table

from simulator.config import SimulatorConfig
from simulator.fsm import EdgeWeighInFSM, FrameProvider
from simulator.models import EdgeState, WeighInOutcome
from simulator.mqtt_client import SmartScaleMqttClient

WINDOW_TITLE: str = "Smart Scale Edge Simulator"
IDLE_BANNER: str = "Press SPACE to weigh in | Q to quit"
RESULT_DISPLAY_SECONDS: float = 10.0

logger = logging.getLogger(__name__)


@dataclass
class _OverlayState:
    status_text: str = IDLE_BANNER
    status_color: tuple[int, int, int] = (40, 40, 40)
    result_text: str = ""
    result_color: tuple[int, int, int] = (40, 40, 40)
    result_expires_at: float = 0.0
    last_bbox: tuple[int, int, int, int] | None = None
    busy: bool = False


def build_argument_parser() -> argparse.ArgumentParser:
    """Create the CLI argument parser for smart-scale-sim."""
    parser = argparse.ArgumentParser(
        prog="smart-scale-sim",
        description="Smart Scale IoT Platform - Python Webcam Edge Client",
    )
    parser.add_argument("--broker-host", dest="mqtt_host", help="MQTT broker hostname")
    parser.add_argument("--broker-port", dest="mqtt_port", type=int, help="MQTT broker port")
    parser.add_argument("--username", dest="mqtt_username", help="Device MQTT username")
    parser.add_argument("--password", dest="mqtt_password", help="Device MQTT password")
    parser.add_argument("--device-id", dest="device_id", help="Edge device/module identifier")
    parser.add_argument(
        "--protocol",
        dest="protocol_mode",
        choices=("smartscale", "iomt"),
        default=None,
        help="MQTT protocol contract: smartscale (smartscale/v1) or iomt (iomt/v1)",
    )
    parser.add_argument(
        "--cluster-id",
        dest="cluster_id",
        default=None,
        help="Logical cluster identifier for iomt/v1 topics (default: home-main)",
    )
    parser.add_argument(
        "--tls-ca-cert",
        dest="tls_ca_cert",
        type=Path,
        default=None,
        help="Path to CA certificate PEM file to enable MQTTS/TLS",
    )
    parser.add_argument(
        "--extra-metric",
        dest="extra_metrics",
        action="append",
        default=None,
        help="Additional IoMT metric in TYPE:VALUE:UNIT format (repeatable, e.g. SPO2_PCT:98.5:%%)",
    )
    parser.add_argument("--camera", dest="camera_index", type=int, help="OpenCV camera index")
    parser.add_argument(
        "--min-weight",
        dest="min_weight_kg",
        type=float,
        help="Lower bound for simulated weight in kg",
    )
    parser.add_argument(
        "--max-weight",
        dest="max_weight_kg",
        type=float,
        help="Upper bound for simulated weight in kg",
    )
    parser.add_argument(
        "--weight",
        dest="fixed_weight_kg",
        type=float,
        help="Fixed weight in kg (overrides random range)",
    )
    parser.add_argument(
        "--max-retries",
        dest="max_retries",
        type=int,
        help="Maximum identification attempts per weigh-in",
    )
    parser.add_argument(
        "--ack-timeout",
        dest="ack_timeout_seconds",
        type=float,
        help="Seconds to wait for HubService acknowledgement",
    )
    parser.add_argument(
        "--retry-delay",
        dest="retry_delay_seconds",
        type=float,
        help="Seconds to wait before capturing a retry frame",
    )
    parser.add_argument(
        "--headless",
        action="store_true",
        help="Capture a single weigh-in from the webcam without opening a GUI window",
    )
    parser.add_argument(
        "--image",
        type=Path,
        default=None,
        help="Run a single headless weigh-in using a local face image file",
    )
    parser.add_argument(
        "--env-file",
        type=Path,
        default=None,
        help="Optional path to a .env file for configuration defaults",
    )
    parser.add_argument(
        "--log-level",
        default="WARNING",
        choices=("DEBUG", "INFO", "WARNING", "ERROR"),
        help="Logging verbosity (default: WARNING)",
    )
    return parser


def resolve_config(args: argparse.Namespace) -> SimulatorConfig:
    """Resolve SimulatorConfig by layering CLI flags over environment and .env defaults."""
    overrides = {
        "mqtt_host": args.mqtt_host,
        "mqtt_port": args.mqtt_port,
        "mqtt_username": args.mqtt_username,
        "mqtt_password": args.mqtt_password,
        "device_id": args.device_id,
        "protocol_mode": args.protocol_mode,
        "cluster_id": args.cluster_id,
        "tls_ca_cert": args.tls_ca_cert,
        "extra_metrics": args.extra_metrics,
        "camera_index": args.camera_index,
        "min_weight_kg": args.min_weight_kg,
        "max_weight_kg": args.max_weight_kg,
        "fixed_weight_kg": args.fixed_weight_kg,
        "max_retries": args.max_retries,
        "ack_timeout_seconds": args.ack_timeout_seconds,
        "retry_delay_seconds": args.retry_delay_seconds,
    }
    return SimulatorConfig.from_env_and_overrides(
        env_file=args.env_file,
        overrides=overrides,
    )


def render_outcome(console: Console, outcome: WeighInOutcome) -> None:
    """Print a structured Rich summary of a weigh-in outcome."""
    table = Table(show_header=False, box=None, padding=(0, 1))
    table.add_column("Field", style="bold cyan")
    table.add_column("Value")

    table.add_row("Correlation ID", outcome.correlation_id)
    table.add_row("Weight", f"{outcome.weight_kg:.2f} kg")
    table.add_row("Attempts", str(outcome.attempts))
    table.add_row("Latency", f"{outcome.elapsed_ms} ms")

    if outcome.is_success:
        table.add_row("Profile", f"{outcome.profile_name} ({outcome.profile_id})")
        if outcome.cosine_distance is not None:
            table.add_row("Cosine Distance", f"{outcome.cosine_distance:.4f}")
        if outcome.measurement_id is not None:
            table.add_row("Measurement ID", outcome.measurement_id)
        console.print(Panel(table, title="Weigh-In Recorded", border_style="green"))
        return

    table.add_row("Reason", outcome.failure_reason or outcome.status.upper())
    if outcome.best_distance is not None:
        table.add_row("Best Distance", f"{outcome.best_distance:.4f}")
    if outcome.failure_message:
        table.add_row("Details", outcome.failure_message)
    border = "yellow" if outcome.status in ("timeout", "extraction_error") else "red"
    console.print(Panel(table, title="Weigh-In Unmatched / Failed", border_style=border))


def _load_image_frame(image_path: Path) -> np.ndarray:
    if not image_path.is_file():
        raise FileNotFoundError(f"Image file not found: {image_path}")
    raw = image_path.read_bytes()
    frame = cv2.imdecode(np.frombuffer(raw, dtype=np.uint8), cv2.IMREAD_COLOR)
    if frame is None:
        raise ValueError(f"Could not decode image file: {image_path}")
    return frame


def _open_camera(camera_index: int) -> cv2.VideoCapture:
    cap = cv2.VideoCapture(camera_index)
    if not cap.isOpened():
        cap.release()
        raise RuntimeError(f"Unable to open camera index {camera_index}.")
    return cap


def _draw_overlay(frame: np.ndarray, overlay: _OverlayState, now: float) -> np.ndarray:
    canvas = frame.copy()
    height, width = canvas.shape[:2]

    if overlay.last_bbox is not None and (overlay.busy or now < overlay.result_expires_at):
        x1, y1, x2, y2 = overlay.last_bbox
        box_color = (60, 200, 80) if overlay.result_color == (34, 139, 34) else (0, 180, 255)
        cv2.rectangle(canvas, (x1, y1), (x2, y2), box_color, 2)

    cv2.rectangle(canvas, (0, 0), (width, 40), overlay.status_color, -1)
    cv2.putText(
        canvas,
        overlay.status_text,
        (12, 27),
        cv2.FONT_HERSHEY_SIMPLEX,
        0.65,
        (255, 255, 255),
        2,
        cv2.LINE_AA,
    )

    if overlay.result_text and now < overlay.result_expires_at:
        cv2.rectangle(canvas, (0, height - 42), (width, height), overlay.result_color, -1)
        cv2.putText(
            canvas,
            overlay.result_text,
            (12, height - 15),
            cv2.FONT_HERSHEY_SIMPLEX,
            0.60,
            (255, 255, 255),
            2,
            cv2.LINE_AA,
        )

    return canvas


def _run_headless(
    config: SimulatorConfig,
    console: Console,
    *,
    image_path: Path | None,
) -> int:
    cap: cv2.VideoCapture | None = None
    frame_provider: FrameProvider

    if image_path is not None:
        static_frame = _load_image_frame(image_path)
        frame_provider = static_frame.copy
        console.print(f"[cyan]Headless image mode:[/cyan] {image_path}")
    else:
        cap = _open_camera(config.camera_index)
        for _ in range(5):
            cap.read()

        def _capture_camera_frame() -> np.ndarray:
            assert cap is not None
            ok, captured = cap.read()
            if not ok or captured is None:
                raise RuntimeError("Failed to read frame from camera.")
            return captured

        frame_provider = _capture_camera_frame
        console.print(f"[cyan]Headless webcam mode:[/cyan] camera #{config.camera_index}")

    try:
        console.print("[dim]Loading face_core ONNX models...[/dim]")
        extractor = FaceExtractor()

        with SmartScaleMqttClient(config) as mqtt_client:
            scheme = "mqtts" if config.tls_ca_cert is not None else "mqtt"
            cluster_suffix = (
                f" (iomt/v1 cluster={config.cluster_id})"
                if config.protocol_mode == "iomt"
                else " (smartscale/v1)"
            )
            console.print(
                f"[green]Connected[/green] to {scheme}://{config.mqtt_host}:{config.mqtt_port} "
                f"as [bold]{config.device_id}[/bold]{cluster_suffix}"
            )

            def _on_state(state: EdgeState, detail: str) -> None:
                console.print(f"[bold blue][{state.value}][/bold blue] {detail}")

            fsm = EdgeWeighInFSM(
                config=config,
                extractor=extractor,
                mqtt_client=mqtt_client,
                frame_provider=frame_provider,
                on_state_change=_on_state,
            )
            outcome = fsm.run_weigh_in()
            render_outcome(console, outcome)
            return 0 if outcome.is_success else 1
    finally:
        if cap is not None:
            cap.release()


def _run_interactive(config: SimulatorConfig, console: Console) -> int:
    cap = _open_camera(config.camera_index)
    frame_lock = threading.Lock()
    state_lock = threading.Lock()
    latest_frame: list[np.ndarray | None] = [None]
    overlay = _OverlayState()
    worker_thread: threading.Thread | None = None

    def _capture_latest_frame() -> np.ndarray:
        with frame_lock:
            current = latest_frame[0]
            if current is None:
                raise RuntimeError("Camera frame buffer is not ready yet.")
            return current.copy()

    def _on_state(state: EdgeState, detail: str) -> None:
        console.print(f"[bold blue][{state.value}][/bold blue] {detail}")
        with state_lock:
            if state == EdgeState.IDLE:
                overlay.status_text = IDLE_BANNER
                overlay.status_color = (40, 40, 40)
            else:
                overlay.status_text = f"[{state.value}] {detail}"
                overlay.status_color = (180, 105, 20)

    try:
        console.print("[dim]Loading face_core ONNX models...[/dim]")
        extractor = FaceExtractor()

        with SmartScaleMqttClient(config) as mqtt_client:
            scheme = "mqtts" if config.tls_ca_cert is not None else "mqtt"
            protocol_line = (
                f"Protocol: iomt/v1 (cluster={config.cluster_id})\n"
                if config.protocol_mode == "iomt"
                else "Protocol: smartscale/v1\n"
            )
            console.print(
                Panel(
                    f"Broker: {scheme}://{config.mqtt_host}:{config.mqtt_port}\n"
                    f"{protocol_line}"
                    f"Device ID: {config.device_id}\n"
                    f"Camera: #{config.camera_index}\n"
                    "Controls: SPACE / ENTER to weigh in | Q to quit",
                    title="Smart Scale Edge Simulator Online",
                    border_style="cyan",
                )
            )

            fsm = EdgeWeighInFSM(
                config=config,
                extractor=extractor,
                mqtt_client=mqtt_client,
                frame_provider=_capture_latest_frame,
                on_state_change=_on_state,
            )

            def _execute_weigh_in() -> None:
                try:
                    outcome = fsm.run_weigh_in()
                    render_outcome(console, outcome)
                    with state_lock:
                        overlay.last_bbox = outcome.last_bbox
                        overlay.result_expires_at = time.monotonic() + RESULT_DISPLAY_SECONDS
                        if outcome.is_success:
                            dist = (
                                f"dist={outcome.cosine_distance:.3f}"
                                if outcome.cosine_distance is not None
                                else ""
                            )
                            overlay.result_text = (
                                f"MATCH: {outcome.profile_name} | {outcome.weight_kg:.2f} kg | "
                                f"{dist} | {outcome.elapsed_ms} ms"
                            )
                            overlay.result_color = (34, 139, 34)
                        else:
                            reason = outcome.failure_reason or outcome.status.upper()
                            overlay.result_text = (
                                f"UNMATCHED ({reason}) | {outcome.weight_kg:.2f} kg | "
                                f"{outcome.attempts} attempt(s)"
                            )
                            overlay.result_color = (40, 40, 190)
                except Exception as exc:
                    logger.exception("Unexpected error during weigh-in cycle")
                    console.print(f"[bold red]Weigh-in error:[/bold red] {exc}")
                    with state_lock:
                        overlay.result_text = f"ERROR: {exc}"
                        overlay.result_color = (40, 40, 190)
                        overlay.result_expires_at = time.monotonic() + RESULT_DISPLAY_SECONDS
                finally:
                    with state_lock:
                        overlay.busy = False
                        overlay.status_text = IDLE_BANNER
                        overlay.status_color = (40, 40, 40)

            while True:
                ok, frame = cap.read()
                if not ok or frame is None:
                    console.print("[red]Camera stream interrupted.[/red]")
                    return 2

                with frame_lock:
                    latest_frame[0] = frame

                with state_lock:
                    overlay_snapshot = _OverlayState(
                        status_text=overlay.status_text,
                        status_color=overlay.status_color,
                        result_text=overlay.result_text,
                        result_color=overlay.result_color,
                        result_expires_at=overlay.result_expires_at,
                        last_bbox=overlay.last_bbox,
                        busy=overlay.busy,
                    )

                display = _draw_overlay(frame, overlay_snapshot, time.monotonic())
                cv2.imshow(WINDOW_TITLE, display)

                key = cv2.waitKey(30) & 0xFF
                if key in (ord("q"), ord("Q"), 27):
                    break
                if cv2.getWindowProperty(WINDOW_TITLE, cv2.WND_PROP_VISIBLE) < 1:
                    break
                if key in (32, 13, 10):
                    with state_lock:
                        if not overlay.busy:
                            overlay.busy = True
                            worker_thread = threading.Thread(
                                target=_execute_weigh_in,
                                name="weigh-in-worker",
                                daemon=True,
                            )
                            worker_thread.start()

            if worker_thread is not None and worker_thread.is_alive():
                worker_thread.join(timeout=2.0)

        console.print("[dim]Disconnected cleanly from MQTT broker.[/dim]")
        return 0
    finally:
        cap.release()
        cv2.destroyAllWindows()


def main(argv: Sequence[str] | None = None) -> int:
    """CLI entry point for the Smart Scale Python Webcam Edge Client."""
    parser = build_argument_parser()
    args = parser.parse_args(argv)

    logging.basicConfig(
        level=getattr(logging, args.log_level),
        format="%(asctime)s %(levelname)s %(name)s: %(message)s",
    )
    console = Console()

    try:
        config = resolve_config(args)
    except Exception as exc:
        console.print(f"[bold red]Configuration error:[/bold red] {exc}")
        return 2

    try:
        if args.headless or args.image is not None:
            return _run_headless(config, console, image_path=args.image)
        return _run_interactive(config, console)
    except KeyboardInterrupt:
        console.print("\n[yellow]Interrupted by user. Disconnecting cleanly...[/yellow]")
        return 0
    except Exception as exc:
        console.print(f"[bold red]Error:[/bold red] {exc}")
        return 2


if __name__ == "__main__":
    sys.exit(main())
