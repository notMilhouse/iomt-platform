"""Tests for manifest JSON Schema validation and ESP32-S3 GPIO hardware safety rules."""

from __future__ import annotations

from copy import deepcopy
from pathlib import Path
from typing import Any

import yaml

from edge_builder.validator import validate_manifest_data, validate_manifest_file

MANIFESTS_DIR = Path(__file__).resolve().parents[2] / "manifests"


def _load_yaml(path: Path) -> dict[str, Any]:
    with path.open("r", encoding="utf-8") as fh:
        return yaml.safe_load(fh)


def test_real_home_scale_manifest_is_valid() -> None:
    report = validate_manifest_file(MANIFESTS_DIR / "home-scale-01.yaml")
    assert report.is_valid, [issue.model_dump() for issue in report.errors]
    assert report.manifest is not None
    assert report.manifest.module_id == "esp32s3-scale-01"
    assert report.manifest.cluster_id == "home-main"


def test_real_clinic_triage_manifest_is_valid() -> None:
    report = validate_manifest_file(MANIFESTS_DIR / "clinic-triage-01.yaml")
    assert report.is_valid, [issue.model_dump() for issue in report.errors]
    assert report.manifest is not None
    assert report.manifest.module_id == "esp32s3-triage-01"
    assert len(report.manifest.sensors) == 3


def test_rejects_invalid_schema() -> None:
    report = validate_manifest_data({"schemaVersion": "1.0", "clusterId": "home-main"})
    assert not report.is_valid
    assert any(issue.code == "SCHEMA_ERROR" for issue in report.errors)


def test_rejects_psram_reserved_gpio() -> None:
    data = _load_yaml(MANIFESTS_DIR / "home-scale-01.yaml")
    data["sensors"][0]["doutGpio"] = 35
    report = validate_manifest_data(data)
    assert not report.is_valid
    assert any(issue.code == "PSRAM_GPIO_RESERVED" for issue in report.errors)


def test_rejects_strapping_gpio_for_sensor() -> None:
    data = _load_yaml(MANIFESTS_DIR / "home-scale-01.yaml")
    data["sensors"][0]["sckGpio"] = 0
    report = validate_manifest_data(data)
    assert not report.is_valid
    assert any(issue.code == "STRAPPING_GPIO_FORBIDDEN" for issue in report.errors)


def test_rejects_camera_dvp_pin_collision() -> None:
    data = _load_yaml(MANIFESTS_DIR / "home-scale-01.yaml")
    # GPIO 13 is CAM_PIN_PCLK on freenove_esp32s3_wroom
    data["sensors"][0]["doutGpio"] = 13
    report = validate_manifest_data(data)
    assert not report.is_valid
    assert any(issue.code == "CAMERA_GPIO_COLLISION" for issue in report.errors)


def test_rejects_duplicate_exclusive_gpio() -> None:
    data = _load_yaml(MANIFESTS_DIR / "home-scale-01.yaml")
    data["feedback"]["buzzerGpio"] = data["sensors"][0]["doutGpio"]
    report = validate_manifest_data(data)
    assert not report.is_valid
    assert any(issue.code == "DUPLICATE_GPIO" for issue in report.errors)


def test_rejects_tls_uri_mismatch() -> None:
    data = _load_yaml(MANIFESTS_DIR / "home-scale-01.yaml")
    data["transport"]["tls"] = False
    data["transport"]["brokerUri"] = "mqtts://192.168.1.50:8883"
    report = validate_manifest_data(data)
    assert not report.is_valid
    assert any(issue.code == "TLS_URI_MISMATCH" for issue in report.errors)


def test_rejects_duplicate_i2c_address_on_shared_bus() -> None:
    data = deepcopy(_load_yaml(MANIFESTS_DIR / "clinic-triage-01.yaml"))
    data["sensors"][2]["i2cAddress"] = data["sensors"][1]["i2cAddress"]
    report = validate_manifest_data(data)
    assert not report.is_valid
    assert any(issue.code == "I2C_ADDRESS_COLLISION" for issue in report.errors)
