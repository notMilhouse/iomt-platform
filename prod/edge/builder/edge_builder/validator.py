"""Manifest JSON Schema validator and ESP32-S3 hardware GPIO safety checker."""

from __future__ import annotations

import json
from collections import defaultdict
from pathlib import Path
from typing import Any, Literal

import yaml
from jsonschema import Draft202012Validator
from pydantic import BaseModel, Field

from edge_builder.boards import (
    BOARD_DEFAULT_CAMERA_PINOUT,
    CAMERA_PINOUTS,
    ESP32S3_PSRAM_FLASH_GPIOS,
    ESP32S3_STRAPPING_GPIOS,
    ESP32S3_USB_OTG_GPIOS,
)
from edge_builder.models import ModuleManifest

Severity = Literal["error", "warning"]
BusKind = Literal["exclusive", "i2c_sda", "i2c_scl", "camera"]
PinCategory = Literal["sensor", "identity_bus", "feedback_output", "feedback_input", "camera"]


class ValidationIssue(BaseModel):
    code: str
    severity: Severity
    field: str
    message: str
    suggestion: str | None = None


class GpioAllocation(BaseModel):
    gpio: int
    owner: str
    field: str
    bus_kind: BusKind
    category: PinCategory
    i2c_address: str | None = None


class ValidationReport(BaseModel):
    manifest_path: str | None = None
    manifest: ModuleManifest | None = None
    issues: list[ValidationIssue] = Field(default_factory=list)
    gpio_allocations: list[GpioAllocation] = Field(default_factory=list)

    @property
    def errors(self) -> list[ValidationIssue]:
        return [issue for issue in self.issues if issue.severity == "error"]

    @property
    def warnings(self) -> list[ValidationIssue]:
        return [issue for issue in self.issues if issue.severity == "warning"]

    @property
    def is_valid(self) -> bool:
        return len(self.errors) == 0


def default_schema_path() -> Path:
    """Resolve the repository's canonical manifest JSON Schema."""
    return Path(__file__).resolve().parents[2] / "manifests" / "schema.json"


def _format_json_path(path_parts: list[Any]) -> str:
    if not path_parts:
        return "<root>"
    rendered: list[str] = []
    for part in path_parts:
        if isinstance(part, int):
            if rendered:
                rendered[-1] = f"{rendered[-1]}[{part}]"
            else:
                rendered.append(f"[{part}]")
        else:
            rendered.append(str(part))
    return ".".join(rendered)


def _load_schema(schema_path: Path) -> dict[str, Any]:
    with schema_path.open("r", encoding="utf-8") as fh:
        return json.load(fh)


def _validate_transport(manifest: ModuleManifest, issues: list[ValidationIssue]) -> None:
    uri = manifest.transport.broker_uri
    tls = manifest.transport.tls

    if uri.startswith("mqtts://") and not tls:
        issues.append(
            ValidationIssue(
                code="TLS_URI_MISMATCH",
                severity="error",
                field="transport.brokerUri",
                message="brokerUri uses 'mqtts://' scheme but transport.tls is false.",
                suggestion="Set transport.tls to true or change brokerUri to 'mqtt://...'.",
            )
        )
    elif uri.startswith("mqtt://") and tls:
        issues.append(
            ValidationIssue(
                code="TLS_URI_MISMATCH",
                severity="error",
                field="transport.brokerUri",
                message="brokerUri uses plaintext 'mqtt://' scheme but transport.tls is true.",
                suggestion="Change brokerUri to 'mqtts://...' or set transport.tls to false.",
            )
        )

    if tls and not manifest.transport.ca_cert_path:
        issues.append(
            ValidationIssue(
                code="MISSING_CA_CERT",
                severity="warning",
                field="transport.caCertPath",
                message="transport.tls is enabled without a caCertPath configured.",
                suggestion="Provide caCertPath to verify the MQTT broker TLS certificate.",
            )
        )


def _collect_user_allocations(
    manifest: ModuleManifest, issues: list[ValidationIssue]
) -> tuple[list[GpioAllocation], list[tuple[str, int, int, str | None]]]:
    """Extract all user-configured GPIOs and I2C device descriptors from the manifest."""
    allocations: list[GpioAllocation] = []
    i2c_devices: list[tuple[str, int, int, str | None]] = []

    for idx, sensor in enumerate(manifest.sensors):
        prefix = f"sensors[{idx}]"
        owner_prefix = f"{prefix} ({sensor.driver})"

        if sensor.driver == "hx711_scale":
            if sensor.dout_gpio is None:
                issues.append(
                    ValidationIssue(
                        code="MISSING_SENSOR_PIN",
                        severity="error",
                        field=f"{prefix}.doutGpio",
                        message="hx711_scale sensor requires doutGpio on ESP32-S3 targets.",
                        suggestion="Assign a free GPIO (for example GPIO 1).",
                    )
                )
            if sensor.sck_gpio is None:
                issues.append(
                    ValidationIssue(
                        code="MISSING_SENSOR_PIN",
                        severity="error",
                        field=f"{prefix}.sckGpio",
                        message="hx711_scale sensor requires sckGpio on ESP32-S3 targets.",
                        suggestion="Assign a free GPIO (for example GPIO 2).",
                    )
                )

        if sensor.dout_gpio is not None:
            allocations.append(
                GpioAllocation(
                    gpio=sensor.dout_gpio,
                    owner=f"{owner_prefix}.doutGpio",
                    field=f"{prefix}.doutGpio",
                    bus_kind="exclusive",
                    category="sensor",
                )
            )
        if sensor.sck_gpio is not None:
            allocations.append(
                GpioAllocation(
                    gpio=sensor.sck_gpio,
                    owner=f"{owner_prefix}.sckGpio",
                    field=f"{prefix}.sckGpio",
                    bus_kind="exclusive",
                    category="sensor",
                )
            )
        if sensor.sda_gpio is not None:
            allocations.append(
                GpioAllocation(
                    gpio=sensor.sda_gpio,
                    owner=f"{owner_prefix}.sdaGpio",
                    field=f"{prefix}.sdaGpio",
                    bus_kind="i2c_sda",
                    category="sensor",
                    i2c_address=sensor.i2c_address,
                )
            )
        if sensor.scl_gpio is not None:
            allocations.append(
                GpioAllocation(
                    gpio=sensor.scl_gpio,
                    owner=f"{owner_prefix}.sclGpio",
                    field=f"{prefix}.sclGpio",
                    bus_kind="i2c_scl",
                    category="sensor",
                    i2c_address=sensor.i2c_address,
                )
            )
        if sensor.sda_gpio is not None and sensor.scl_gpio is not None:
            i2c_devices.append((owner_prefix, sensor.sda_gpio, sensor.scl_gpio, sensor.i2c_address))

        if sensor.model_extra:
            for extra_key, extra_val in sorted(sensor.model_extra.items()):
                if extra_key.endswith("Gpio") and isinstance(extra_val, int) and not isinstance(extra_val, bool):
                    allocations.append(
                        GpioAllocation(
                            gpio=extra_val,
                            owner=f"{owner_prefix}.{extra_key}",
                            field=f"{prefix}.{extra_key}",
                            bus_kind="exclusive",
                            category="sensor",
                        )
                    )

    if manifest.identity.fallback and manifest.identity.fallback.bus:
        bus = manifest.identity.fallback.bus
        fb_prefix = "identity.fallback.bus"
        fb_owner = f"fallback ({manifest.identity.fallback.engine})"
        spi_pins = [
            ("csGpio", bus.cs_gpio),
            ("sckGpio", bus.sck_gpio),
            ("mosiGpio", bus.mosi_gpio),
            ("misoGpio", bus.miso_gpio),
            ("rstGpio", bus.rst_gpio),
        ]
        for pin_name, pin_val in spi_pins:
            if pin_val is not None:
                allocations.append(
                    GpioAllocation(
                        gpio=pin_val,
                        owner=f"{fb_owner}.{pin_name}",
                        field=f"{fb_prefix}.{pin_name}",
                        bus_kind="exclusive",
                        category="identity_bus",
                    )
                )
        if bus.sda_gpio is not None:
            allocations.append(
                GpioAllocation(
                    gpio=bus.sda_gpio,
                    owner=f"{fb_owner}.sdaGpio",
                    field=f"{fb_prefix}.sdaGpio",
                    bus_kind="i2c_sda",
                    category="identity_bus",
                    i2c_address=bus.i2c_address,
                )
            )
        if bus.scl_gpio is not None:
            allocations.append(
                GpioAllocation(
                    gpio=bus.scl_gpio,
                    owner=f"{fb_owner}.sclGpio",
                    field=f"{fb_prefix}.sclGpio",
                    bus_kind="i2c_scl",
                    category="identity_bus",
                    i2c_address=bus.i2c_address,
                )
            )
        if bus.sda_gpio is not None and bus.scl_gpio is not None:
            i2c_devices.append((fb_owner, bus.sda_gpio, bus.scl_gpio, bus.i2c_address))

    if manifest.feedback:
        feedback_pins: list[tuple[str, int | None, PinCategory]] = [
            ("statusLedGpio", manifest.feedback.status_led_gpio, "feedback_output"),
            ("buzzerGpio", manifest.feedback.buzzer_gpio, "feedback_output"),
            ("enrollButtonGpio", manifest.feedback.enroll_button_gpio, "feedback_input"),
        ]
        for pin_name, pin_val, category in feedback_pins:
            if pin_val is not None:
                allocations.append(
                    GpioAllocation(
                        gpio=pin_val,
                        owner=f"feedback.{pin_name}",
                        field=f"feedback.{pin_name}",
                        bus_kind="exclusive",
                        category=category,
                    )
                )

    return allocations, i2c_devices


def _validate_esp32s3_hardware(
    manifest: ModuleManifest,
    issues: list[ValidationIssue],
    all_allocations: list[GpioAllocation],
) -> None:
    board_default_cam = BOARD_DEFAULT_CAMERA_PINOUT.get(manifest.target_board)
    explicit_cam = manifest.identity.camera_pinout

    if manifest.identity.modality == "face_embedding" and explicit_cam is None:
        if board_default_cam is not None:
            issues.append(
                ValidationIssue(
                    code="CAMERA_PINOUT_INFERRED",
                    severity="warning",
                    field="identity.cameraPinout",
                    message=(
                        f"identity.cameraPinout omitted; inferred '{board_default_cam}' "
                        f"from targetBoard '{manifest.target_board}'."
                    ),
                    suggestion=f"Explicitly set identity.cameraPinout: {board_default_cam}.",
                )
            )
        else:
            issues.append(
                ValidationIssue(
                    code="MISSING_CAMERA_PINOUT",
                    severity="warning",
                    field="identity.cameraPinout",
                    message=(
                        "face_embedding modality on esp32s3_devkitc has no default cameraPinout; "
                        "DVP pin collision checks cannot run without a preset."
                    ),
                    suggestion="Specify identity.cameraPinout or use a camera board target.",
                )
            )

    if explicit_cam is not None and board_default_cam is not None and explicit_cam != board_default_cam:
        issues.append(
            ValidationIssue(
                code="CAMERA_BOARD_MISMATCH",
                severity="warning",
                field="identity.cameraPinout",
                message=(
                    f"cameraPinout '{explicit_cam}' does not match targetBoard "
                    f"'{manifest.target_board}' default '{board_default_cam}'."
                ),
                suggestion=f"Use cameraPinout '{board_default_cam}' or match targetBoard.",
            )
        )

    active_cam_pinout = manifest.effective_camera_pinout()
    reserved_cam_pins: dict[int, str] = {}
    if active_cam_pinout is not None and active_cam_pinout in CAMERA_PINOUTS:
        reserved_cam_pins = CAMERA_PINOUTS[active_cam_pinout]
        for cam_gpio, signal_name in sorted(reserved_cam_pins.items()):
            all_allocations.append(
                GpioAllocation(
                    gpio=cam_gpio,
                    owner=f"camera ({active_cam_pinout}) {signal_name}",
                    field="identity.cameraPinout",
                    bus_kind="camera",
                    category="camera",
                )
            )

    user_allocations, i2c_devices = _collect_user_allocations(manifest, issues)
    all_allocations.extend(user_allocations)

    # Check per-pin hardware safety rules.
    for alloc in user_allocations:
        gpio = alloc.gpio

        if gpio in ESP32S3_PSRAM_FLASH_GPIOS:
            issues.append(
                ValidationIssue(
                    code="PSRAM_GPIO_RESERVED",
                    severity="error",
                    field=alloc.field,
                    message=(
                        f"GPIO {gpio} ({alloc.owner}) is reserved for ESP32-S3 Octal PSRAM/Flash "
                        "(GPIO 26-37) and cannot be assigned."
                    ),
                    suggestion="Select a free GPIO outside 26-37 (for example 1, 2, 14, 21, 38-44, 47, 48).",
                )
            )

        if gpio in ESP32S3_STRAPPING_GPIOS:
            strap_desc = ESP32S3_STRAPPING_GPIOS[gpio]
            if alloc.category == "feedback_input" and gpio == 0:
                issues.append(
                    ValidationIssue(
                        code="STRAPPING_GPIO_WARNING",
                        severity="warning",
                        field=alloc.field,
                        message=(
                            f"GPIO 0 ({alloc.owner}) is the ESP32-S3 {strap_desc}; ensure the "
                            "button is active-low and never held during boot."
                        ),
                    )
                )
            else:
                issues.append(
                    ValidationIssue(
                        code="STRAPPING_GPIO_FORBIDDEN",
                        severity="error",
                        field=alloc.field,
                        message=(
                            f"GPIO {gpio} ({alloc.owner}) is an ESP32-S3 strapping pin "
                            f"({strap_desc}) and must not be assigned to sensors, buses, or outputs."
                        ),
                        suggestion="Avoid strapping GPIOs 0, 3, 45, and 46.",
                    )
                )

        if gpio in reserved_cam_pins and active_cam_pinout is not None:
            cam_sig = reserved_cam_pins[gpio]
            issues.append(
                ValidationIssue(
                    code="CAMERA_GPIO_COLLISION",
                    severity="error",
                    field=alloc.field,
                    message=(
                        f"GPIO {gpio} ({alloc.owner}) conflicts with reserved camera DVP signal "
                        f"'{cam_sig}' on preset '{active_cam_pinout}'."
                    ),
                    suggestion="Reassign this peripheral pin to a GPIO not used by the camera DVP bus.",
                )
            )

        if gpio in ESP32S3_USB_OTG_GPIOS:
            issues.append(
                ValidationIssue(
                    code="USB_OTG_GPIO_WARNING",
                    severity="warning",
                    field=alloc.field,
                    message=(
                        f"GPIO {gpio} ({alloc.owner}) is shared with native USB-Serial-JTAG "
                        "(GPIO 19/20); serial flashing over native USB will be unavailable."
                    ),
                )
            )

    # Check duplicate GPIO assignments across sensors, fallback bus, and feedback pins.
    by_gpio: dict[int, list[GpioAllocation]] = defaultdict(list)
    for alloc in user_allocations:
        by_gpio[alloc.gpio].append(alloc)

    for gpio, allocs in sorted(by_gpio.items()):
        if len(allocs) <= 1:
            continue
        bus_kinds = {a.bus_kind for a in allocs}
        # Shared I2C bus pins are valid when all owners agree on the exact same role (SDA or SCL).
        if bus_kinds in ({"i2c_sda"}, {"i2c_scl"}):
            continue
        owners = ", ".join(a.owner for a in allocs)
        issues.append(
            ValidationIssue(
                code="DUPLICATE_GPIO",
                severity="error",
                field=allocs[1].field,
                message=f"GPIO {gpio} is assigned multiple times: {owners}.",
                suggestion="Assign unique GPIOs to each peripheral (only shared I2C SDA/SCL buses may reuse pins).",
            )
        )

    # Check duplicate I2C addresses on the same (sdaGpio, sclGpio) bus.
    i2c_buses: dict[tuple[int, int], list[tuple[str, str | None]]] = defaultdict(list)
    for owner, sda, scl, addr in i2c_devices:
        i2c_buses[(sda, scl)].append((owner, addr))

    for (sda, scl), devices in sorted(i2c_buses.items()):
        seen_addrs: dict[str, str] = {}
        for owner, addr in devices:
            if addr is None:
                continue
            norm_addr = addr.lower()
            if norm_addr in seen_addrs:
                issues.append(
                    ValidationIssue(
                        code="I2C_ADDRESS_COLLISION",
                        severity="error",
                        field=owner,
                        message=(
                            f"Duplicate I2C address {addr} on bus (SDA=GPIO {sda}, SCL=GPIO {scl}) "
                            f"between {seen_addrs[norm_addr]} and {owner}."
                        ),
                        suggestion="Configure a distinct I2C address or move one device to a separate bus.",
                    )
                )
            else:
                seen_addrs[norm_addr] = owner


def validate_manifest_data(
    raw_data: Any,
    *,
    schema_path: Path | None = None,
    manifest_path: str | None = None,
) -> ValidationReport:
    """Validate parsed manifest dictionary against JSON Schema and ESP32-S3 hardware safety rules."""
    resolved_schema = schema_path or default_schema_path()
    schema = _load_schema(resolved_schema)
    validator = Draft202012Validator(schema)

    issues: list[ValidationIssue] = []

    if not isinstance(raw_data, dict):
        issues.append(
            ValidationIssue(
                code="SCHEMA_ERROR",
                severity="error",
                field="<root>",
                message="Manifest root document must be a YAML mapping/object.",
            )
        )
        return ValidationReport(manifest_path=manifest_path, issues=issues)

    schema_errors = sorted(
        validator.iter_errors(raw_data),
        key=lambda err: (_format_json_path(list(err.absolute_path)), err.message),
    )
    if schema_errors:
        for err in schema_errors:
            issues.append(
                ValidationIssue(
                    code="SCHEMA_ERROR",
                    severity="error",
                    field=_format_json_path(list(err.absolute_path)),
                    message=err.message,
                )
            )
        return ValidationReport(manifest_path=manifest_path, issues=issues)

    manifest = ModuleManifest.model_validate(raw_data)
    allocations: list[GpioAllocation] = []

    _validate_transport(manifest, issues)
    if manifest.is_esp32s3:
        _validate_esp32s3_hardware(manifest, issues, allocations)

    allocations.sort(key=lambda item: (item.gpio, item.owner))
    return ValidationReport(
        manifest_path=manifest_path,
        manifest=manifest,
        issues=issues,
        gpio_allocations=allocations,
    )


def validate_manifest_file(
    manifest_path: Path,
    *,
    schema_path: Path | None = None,
) -> ValidationReport:
    """Load a YAML manifest file from disk and run full schema + hardware validation."""
    resolved_manifest = manifest_path.resolve()
    if not resolved_manifest.is_file():
        return ValidationReport(
            manifest_path=str(resolved_manifest),
            issues=[
                ValidationIssue(
                    code="FILE_NOT_FOUND",
                    severity="error",
                    field="<file>",
                    message=f"Manifest file does not exist: {resolved_manifest}",
                )
            ],
        )

    try:
        with resolved_manifest.open("r", encoding="utf-8") as fh:
            raw_data = yaml.safe_load(fh)
    except yaml.YAMLError as exc:
        return ValidationReport(
            manifest_path=str(resolved_manifest),
            issues=[
                ValidationIssue(
                    code="YAML_PARSE_ERROR",
                    severity="error",
                    field="<file>",
                    message=f"Failed to parse YAML manifest: {exc}",
                )
            ],
        )

    return validate_manifest_data(
        raw_data,
        schema_path=schema_path,
        manifest_path=str(resolved_manifest),
    )
