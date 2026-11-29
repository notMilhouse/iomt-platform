"""Tests for ESP-IDF sdkconfig, C header, and NVS CSV artifact generation."""

from __future__ import annotations

from pathlib import Path

from edge_builder.generator import (
    NVS_PLACEHOLDERS,
    generate_artifacts,
    render_module_header,
    render_nvs_csv,
    render_sdkconfig,
)
from edge_builder.validator import validate_manifest_file

MANIFESTS_DIR = Path(__file__).resolve().parents[2] / "manifests"


def test_render_sdkconfig_contains_expected_kconfig_symbols() -> None:
    report = validate_manifest_file(MANIFESTS_DIR / "home-scale-01.yaml")
    assert report.is_valid and report.manifest is not None

    sdkconfig = render_sdkconfig(report.manifest)
    assert 'CONFIG_IDF_TARGET="esp32s3"' in sdkconfig
    assert "CONFIG_SPIRAM=y" in sdkconfig
    assert "CONFIG_SCALE_CAMERA_BOARD_FREENOVE_S3_WROOM=y" in sdkconfig
    assert 'CONFIG_SCALE_CLUSTER_ID="home-main"' in sdkconfig
    assert 'CONFIG_SCALE_DEVICE_ID="esp32s3-scale-01"' in sdkconfig
    assert "CONFIG_SCALE_HX711_DOUT_GPIO=1" in sdkconfig
    assert "CONFIG_SCALE_HX711_SCK_GPIO=2" in sdkconfig
    assert "CONFIG_SCALE_PROTOCOL_IOMT=y" in sdkconfig
    assert "CONFIG_SCALE_ENABLE_TLS=y" in sdkconfig


def test_render_module_header_contains_expected_macros() -> None:
    report = validate_manifest_file(MANIFESTS_DIR / "clinic-triage-01.yaml")
    assert report.is_valid and report.manifest is not None

    header = render_module_header(report.manifest)
    assert '#define MODULE_CLUSTER_ID "clinic-triage-a"' in header
    assert '#define MODULE_DEVICE_ID "esp32s3-triage-01"' in header
    assert "#define MODULE_CAPABILITIES_JSON " in header
    assert "#define MODULE_HX711_DOUT_GPIO 1" in header
    assert "#define MODULE_HX711_SCK_GPIO 2" in header
    assert "#define MODULE_SENSOR_MAX30102_SPO2_ENABLED 1" in header
    assert "#define MODULE_SENSOR_MLX90614_TEMP_ENABLED 1" in header
    assert "#define MODULE_IDENTITY_FALLBACK_ENABLED 1" in header


def test_render_nvs_csv_uses_placeholders_or_env_vars() -> None:
    report = validate_manifest_file(MANIFESTS_DIR / "home-scale-01.yaml")
    assert report.is_valid and report.manifest is not None

    csv_default, populated_default = render_nvs_csv(report.manifest, env={})
    assert populated_default == ()
    assert NVS_PLACEHOLDERS["WIFI_SSID"] in csv_default
    assert NVS_PLACEHOLDERS["MQTT_PASSWORD"] in csv_default
    assert "scale_net,namespace,," in csv_default
    assert "scale_cal,namespace,," in csv_default

    csv_env, populated_env = render_nvs_csv(
        report.manifest,
        env={
            "WIFI_SSID": "HomeNet",
            "WIFI_PASSWORD": "SecretWifiPassword",
            "MQTT_USERNAME": "esp32s3-scale-01",
            "MQTT_PASSWORD": "SecretMqttPassword",
        },
    )
    assert set(populated_env) == {"WIFI_SSID", "WIFI_PASSWORD", "MQTT_USERNAME", "MQTT_PASSWORD"}
    assert "wifi_ssid,data,string,HomeNet" in csv_env
    assert "mqtt_user,data,string,esp32s3-scale-01" in csv_env


def test_generate_artifacts_writes_all_three_files(tmp_path: Path) -> None:
    report = validate_manifest_file(MANIFESTS_DIR / "home-scale-01.yaml")
    assert report.is_valid and report.manifest is not None

    artifacts = generate_artifacts(report.manifest, tmp_path / "out", env={})
    assert artifacts.sdkconfig_path.is_file()
    assert artifacts.header_path.is_file()
    assert artifacts.nvs_csv_path.is_file()
