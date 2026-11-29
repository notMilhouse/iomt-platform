"""Interactive CLI for validating IoMT module manifests and building ESP32-S3 firmware."""

from __future__ import annotations

import shlex
import subprocess
from pathlib import Path
from typing import Annotated, Any

import typer
import yaml
from rich.console import Console
from rich.panel import Panel
from rich.prompt import Confirm, IntPrompt, Prompt
from rich.table import Table

from edge_builder.boards import BOARD_DEFAULT_CAMERA_PINOUT, ESP32S3_BOARDS
from edge_builder.generator import (
    GeneratedArtifacts,
    default_firmware_dir,
    default_output_dir,
    generate_artifacts,
)
from edge_builder.validator import (
    ValidationReport,
    validate_manifest_data,
    validate_manifest_file,
)

DEFAULT_IDF_DOCKER_IMAGE = "espressif/idf:v5.5.1"

app = typer.Typer(
    name="edge-builder",
    help=(
        "Validate declarative IoMT edge module manifests, generate ESP-IDF firmware "
        "configuration artifacts, and orchestrate ESP32-S3 firmware builds."
    ),
    no_args_is_help=True,
)


def _console() -> Console:
    return Console()


def _render_validation_report(console: Console, report: ValidationReport) -> None:
    if report.manifest is not None:
        m = report.manifest
        sensor_list = ", ".join(s.driver for s in m.sensors)
        summary = (
            f"[bold]Cluster:[/bold] {m.cluster_id}   "
            f"[bold]Module:[/bold] {m.module_id}   "
            f"[bold]Board:[/bold] {m.target_board}\n"
            f"[bold]Transport:[/bold] {m.transport.protocol} ({m.transport.contract}, "
            f"TLS={'on' if m.transport.tls else 'off'}) -> {m.transport.broker_uri}\n"
            f"[bold]Identity:[/bold] {m.identity.modality}"
            + (f" ({m.identity.engine})" if m.identity.engine else "")
            + (f" [camera: {m.effective_camera_pinout()}]" if m.effective_camera_pinout() else "")
            + f"\n[bold]Sensors:[/bold] {sensor_list}"
        )
        console.print(Panel(summary, title="IoMT Module Manifest", border_style="cyan"))

    if report.gpio_allocations:
        gpio_table = Table(title="ESP32-S3 GPIO Allocation Map", show_lines=False)
        gpio_table.add_column("GPIO", justify="right", style="bold cyan", no_wrap=True)
        gpio_table.add_column("Bus / Role", style="magenta", no_wrap=True)
        gpio_table.add_column("Assigned Owner", style="white")
        gpio_table.add_column("Details", style="dim")

        for alloc in report.gpio_allocations:
            details = f"I2C addr {alloc.i2c_address}" if alloc.i2c_address else alloc.category
            gpio_table.add_row(str(alloc.gpio), alloc.bus_kind, alloc.owner, details)
        console.print(gpio_table)

    if report.issues:
        issue_table = Table(title="Validation Findings", show_lines=True)
        issue_table.add_column("Severity", no_wrap=True)
        issue_table.add_column("Code", style="bold", no_wrap=True)
        issue_table.add_column("Field", style="cyan")
        issue_table.add_column("Message")

        for issue in report.issues:
            sev_markup = (
                "[bold red]ERROR[/bold red]" if issue.severity == "error" else "[bold yellow]WARN[/bold yellow]"
            )
            msg = issue.message
            if issue.suggestion:
                msg = f"{msg}\n[dim]Hint: {issue.suggestion}[/dim]"
            issue_table.add_row(sev_markup, issue.code, issue.field, msg)
        console.print(issue_table)

    if report.is_valid:
        warn_suffix = f" ({len(report.warnings)} warning(s))" if report.warnings else ""
        console.print(f"[bold green]PASS:[/bold green] Manifest is valid{warn_suffix}.")
    else:
        console.print(
            f"[bold red]FAIL:[/bold red] Manifest failed validation with "
            f"{len(report.errors)} error(s) and {len(report.warnings)} warning(s)."
        )


def _render_generated_artifacts(console: Console, artifacts: GeneratedArtifacts) -> None:
    table = Table(title="Generated Firmware Artifacts", show_lines=False)
    table.add_column("Artifact", style="bold cyan", no_wrap=True)
    table.add_column("Path", style="white")
    table.add_row("Kconfig Overrides", str(artifacts.sdkconfig_path))
    table.add_row("C/C++ Config Header", str(artifacts.header_path))
    table.add_row("NVS Credentials CSV", str(artifacts.nvs_csv_path))
    console.print(table)

    if artifacts.populated_secret_keys:
        keys = ", ".join(artifacts.populated_secret_keys)
        console.print(
            f"[yellow]Notice:[/yellow] Populated NVS credentials from environment ({keys}). "
            "Keep nvs_credentials.csv out of version control."
        )
    else:
        console.print(
            "[dim]NVS template written with placeholder markers. Set WIFI_SSID, WIFI_PASSWORD, "
            "MQTT_USERNAME, and MQTT_PASSWORD before provisioning a physical device.[/dim]"
        )


def build_idf_command(
    *,
    firmware_dir: Path,
    sdkconfig_generated: Path,
    use_docker: bool = False,
    idf_image: str = DEFAULT_IDF_DOCKER_IMAGE,
) -> list[str]:
    """Construct the exact `idf.py` or containerized `docker run ... idf.py` command."""
    resolved_fw = firmware_dir.resolve()
    resolved_sdk = sdkconfig_generated.resolve()

    if not use_docker:
        sdkconfig_defaults = f"sdkconfig.defaults;{resolved_sdk}"
        return [
            "idf.py",
            "-C",
            str(resolved_fw),
            f"-DSDKCONFIG_DEFAULTS={sdkconfig_defaults}",
            "set-target",
            "esp32s3",
            "build",
        ]

    cmd = ["docker", "run", "--rm", "-v", f"{resolved_fw}:/project"]
    try:
        rel_sdk = resolved_sdk.relative_to(resolved_fw)
        container_sdk_path = f"/project/{rel_sdk.as_posix()}"
    except ValueError:
        cmd.extend(["-v", f"{resolved_sdk.parent}:/generated"])
        container_sdk_path = f"/generated/{resolved_sdk.name}"

    container_defaults = f"sdkconfig.defaults;{container_sdk_path}"
    cmd.extend(
        [
            "-w",
            "/project",
            idf_image,
            "idf.py",
            f"-DSDKCONFIG_DEFAULTS={container_defaults}",
            "set-target",
            "esp32s3",
            "build",
        ]
    )
    return cmd


@app.command()
def validate(
    manifest: Annotated[Path, typer.Argument(help="Path to the YAML module manifest.")],
    schema: Annotated[
        Path | None,
        typer.Option("--schema", help="Optional path to a custom JSON Schema file."),
    ] = None,
) -> None:
    """Validate a module manifest against JSON Schema and ESP32-S3 hardware GPIO rules."""
    console = _console()
    report = validate_manifest_file(manifest, schema_path=schema)
    _render_validation_report(console, report)
    if not report.is_valid:
        raise typer.Exit(code=1)


@app.command()
def configure(
    manifest: Annotated[Path, typer.Argument(help="Path to the YAML module manifest.")],
    out: Annotated[
        Path | None,
        typer.Option(
            "--out",
            "-o",
            help="Output directory for generated artifacts (defaults to prod/edge/firmware/generated/<moduleId>/).",
        ),
    ] = None,
    schema: Annotated[
        Path | None,
        typer.Option("--schema", help="Optional path to a custom JSON Schema file."),
    ] = None,
) -> None:
    """Validate a manifest and generate sdkconfig.generated, module_config.h, and nvs_credentials.csv."""
    console = _console()
    report = validate_manifest_file(manifest, schema_path=schema)
    _render_validation_report(console, report)
    if not report.is_valid or report.manifest is None:
        raise typer.Exit(code=1)

    target_out = out if out is not None else default_output_dir(report.manifest.module_id)
    artifacts = generate_artifacts(report.manifest, target_out)
    _render_generated_artifacts(console, artifacts)


@app.command()
def init(
    out: Annotated[
        Path,
        typer.Option("--out", "-o", help="Destination path for the newly generated YAML manifest."),
    ],
    schema: Annotated[
        Path | None,
        typer.Option("--schema", help="Optional path to a custom JSON Schema file."),
    ] = None,
) -> None:
    """Interactive wizard to scaffold and validate a new IoMT edge module YAML manifest."""
    console = _console()
    console.print(
        Panel(
            "Answer the prompts below to create a schema-validated IoMT edge module manifest.",
            title="edge-builder init",
            border_style="cyan",
        )
    )

    cluster_id = Prompt.ask("Cluster ID", default="home-main")
    module_id = Prompt.ask("Module ID", default="esp32s3-scale-01")
    display_name = Prompt.ask("Display Name", default="Home Smart Scale 01")
    target_board = Prompt.ask(
        "Target Board",
        choices=[
            "esp32s3_freenove_cam",
            "esp32s3_eye",
            "esp32s3_xiao_sense",
            "esp32s3_devkitc",
            "simulator_host",
        ],
        default="esp32s3_freenove_cam",
    )

    protocol = Prompt.ask("MQTT Protocol", choices=["mqtt5", "mqtt311"], default="mqtt5")
    contract = Prompt.ask("Telemetry Contract", choices=["iomt/v1", "smartscale/v1"], default="iomt/v1")
    tls_enabled = Confirm.ask("Enable TLS (MQTTS)", default=True)
    default_uri = "mqtts://192.168.1.50:8883" if tls_enabled else "mqtt://192.168.1.50:1883"
    broker_uri = Prompt.ask("MQTT Broker URI", default=default_uri)

    transport: dict[str, Any] = {
        "protocol": protocol,
        "contract": contract,
        "tls": tls_enabled,
        "brokerUri": broker_uri,
        "qos": 1,
        "keepaliveSeconds": 60,
    }
    if tls_enabled:
        ca_cert = Prompt.ask("CA Certificate Path", default="../../fog/certs/ca.crt")
        if ca_cert.strip():
            transport["caCertPath"] = ca_cert.strip()

    modality = Prompt.ask(
        "Primary Identity Modality",
        choices=["face_embedding", "fingerprint_template", "rfid_badge", "manual_pin"],
        default="face_embedding",
    )
    identity: dict[str, Any] = {"modality": modality, "maxRetries": 3}

    if modality == "face_embedding":
        default_engine = "esp_dl_mobilefacenet" if target_board in ESP32S3_BOARDS else "face_core_insightface"
        engine = Prompt.ask(
            "Face Inference Engine",
            choices=["esp_dl_mobilefacenet", "face_core_insightface"],
            default=default_engine,
        )
        identity["engine"] = engine
        default_model = "espdl:mfn_s8:v1" if engine == "esp_dl_mobilefacenet" else "buffalo_s:w600k_mbf:v1"
        identity["modelVersion"] = Prompt.ask("Embedding Model Version", default=default_model)
        if target_board in ESP32S3_BOARDS:
            default_cam = BOARD_DEFAULT_CAMERA_PINOUT.get(target_board) or "freenove_esp32s3_wroom"
            identity["cameraPinout"] = Prompt.ask(
                "Camera DVP Pinout Preset",
                choices=["freenove_esp32s3_wroom", "esp32s3_eye", "xiao_esp32s3_sense"],
                default=default_cam,
            )
    elif modality == "fingerprint_template":
        identity["engine"] = "r503_uart_fingerprint"
    elif modality == "rfid_badge":
        identity["engine"] = Prompt.ask(
            "RFID/NFC Reader Engine",
            choices=["rc522_spi_rfid", "pn532_i2c_nfc"],
            default="rc522_spi_rfid",
        )
    else:
        identity["engine"] = "keypad_pin"

    hx711_sensor: dict[str, Any] = {
        "driver": "hx711_scale",
        "metrics": ["WEIGHT_KG"],
        "samplingRateHz": 10,
    }
    if target_board in ESP32S3_BOARDS:
        hx711_sensor["doutGpio"] = IntPrompt.ask("HX711 DOUT GPIO", default=1)
        hx711_sensor["sckGpio"] = IntPrompt.ask("HX711 SCK GPIO", default=2)
    hx711_sensor["stabilizationToleranceKg"] = float(Prompt.ask("Weight Stabilization Tolerance (kg)", default="0.05"))
    hx711_sensor["stabilizationSamples"] = IntPrompt.ask("Weight Stabilization Samples", default=10)

    manifest_dict: dict[str, Any] = {
        "schemaVersion": "1.0",
        "clusterId": cluster_id,
        "moduleId": module_id,
        "displayName": display_name,
        "targetBoard": target_board,
        "transport": transport,
        "identity": identity,
        "sensors": [hx711_sensor],
    }

    if target_board in ESP32S3_BOARDS and Confirm.ask(
        "Configure status LED, buzzer, and enroll button GPIOs?", default=True
    ):
        manifest_dict["feedback"] = {
            "statusLedGpio": IntPrompt.ask("Status LED GPIO", default=48),
            "buzzerGpio": IntPrompt.ask("Buzzer GPIO", default=47),
            "enrollButtonGpio": IntPrompt.ask("Enroll Button GPIO", default=21),
        }

    report = validate_manifest_data(manifest_dict, schema_path=schema, manifest_path=str(out))
    _render_validation_report(console, report)
    if not report.is_valid:
        console.print("[bold red]Aborted:[/bold red] Manifest was not written due to validation errors.")
        raise typer.Exit(code=1)

    resolved_out = out.resolve()
    resolved_out.parent.mkdir(parents=True, exist_ok=True)
    yaml_text = yaml.safe_dump(manifest_dict, sort_keys=False)
    resolved_out.write_text(yaml_text, encoding="utf-8")
    console.print(f"[bold green]Written validated manifest to:[/bold green] {resolved_out}")


@app.command()
def build(
    manifest: Annotated[Path, typer.Argument(help="Path to the YAML module manifest.")],
    firmware_dir: Annotated[
        Path | None,
        typer.Option(
            "--firmware-dir",
            help="Path to the ESP-IDF firmware directory (defaults to prod/edge/firmware).",
        ),
    ] = None,
    out: Annotated[
        Path | None,
        typer.Option(
            "--out",
            "-o",
            help="Output directory for generated config files (defaults to prod/edge/firmware/generated/<moduleId>/).",
        ),
    ] = None,
    schema: Annotated[
        Path | None,
        typer.Option("--schema", help="Optional path to a custom JSON Schema file."),
    ] = None,
    docker: Annotated[
        bool,
        typer.Option("--docker", help="Run the ESP-IDF build inside an espressif/idf Docker container."),
    ] = False,
    idf_image: Annotated[
        str,
        typer.Option("--idf-image", help="Docker image tag used when --docker is enabled."),
    ] = DEFAULT_IDF_DOCKER_IMAGE,
    dry_run: Annotated[
        bool,
        typer.Option("--dry-run", help="Generate artifacts and display the build command without running it."),
    ] = False,
) -> None:
    """Validate, generate firmware configuration artifacts, and compile via idf.py or Docker."""
    console = _console()
    report = validate_manifest_file(manifest, schema_path=schema)
    _render_validation_report(console, report)
    if not report.is_valid or report.manifest is None:
        raise typer.Exit(code=1)

    if not report.manifest.is_esp32s3:
        console.print(
            f"[bold red]FAIL:[/bold red] targetBoard '{report.manifest.target_board}' is not an "
            "ESP32-S3 firmware target."
        )
        raise typer.Exit(code=1)

    resolved_fw = (firmware_dir if firmware_dir is not None else default_firmware_dir()).resolve()
    target_out = out if out is not None else default_output_dir(report.manifest.module_id)
    artifacts = generate_artifacts(report.manifest, target_out)
    _render_generated_artifacts(console, artifacts)

    cmd = build_idf_command(
        firmware_dir=resolved_fw,
        sdkconfig_generated=artifacts.sdkconfig_path,
        use_docker=docker,
        idf_image=idf_image,
    )
    rendered_cmd = shlex.join(cmd)

    if dry_run:
        console.print(
            Panel(
                rendered_cmd,
                title="Dry-Run Build Command",
                border_style="green",
            )
        )
        return

    console.print(f"[cyan]Executing:[/cyan] {rendered_cmd}")
    try:
        completed = subprocess.run(cmd, check=False)
    except FileNotFoundError as exc:
        binary = cmd[0]
        console.print(f"[bold red]FAIL:[/bold red] Required tool '{binary}' was not found on PATH ({exc}).")
        raise typer.Exit(code=1) from exc

    if completed.returncode != 0:
        raise typer.Exit(code=completed.returncode)


def main() -> None:
    """Entry point for the `edge-builder` console script."""
    app()


if __name__ == "__main__":
    main()
