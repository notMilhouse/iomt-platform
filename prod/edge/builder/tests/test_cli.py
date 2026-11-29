"""CLI end-to-end tests for edge-builder validate, configure, and build --dry-run."""

from __future__ import annotations

from pathlib import Path

from typer.testing import CliRunner

from edge_builder.cli import app

MANIFESTS_DIR = Path(__file__).resolve().parents[2] / "manifests"
runner = CliRunner()


def test_cli_validate_passes_on_valid_manifests() -> None:
    for filename in ("home-scale-01.yaml", "clinic-triage-01.yaml"):
        result = runner.invoke(app, ["validate", str(MANIFESTS_DIR / filename)])
        assert result.exit_code == 0, result.output
        assert "PASS:" in result.output


def test_cli_validate_fails_on_missing_file(tmp_path: Path) -> None:
    result = runner.invoke(app, ["validate", str(tmp_path / "does-not-exist.yaml")])
    assert result.exit_code == 1
    assert "FAIL:" in result.output


def test_cli_configure_writes_artifacts(tmp_path: Path) -> None:
    out_dir = tmp_path / "generated"
    result = runner.invoke(
        app,
        ["configure", str(MANIFESTS_DIR / "home-scale-01.yaml"), "--out", str(out_dir)],
    )
    assert result.exit_code == 0, result.output
    assert (out_dir / "sdkconfig.generated").is_file()
    assert (out_dir / "module_config.h").is_file()
    assert (out_dir / "nvs_credentials.csv").is_file()


def test_cli_build_dry_run_native_and_docker(tmp_path: Path) -> None:
    out_dir = tmp_path / "build_out"
    res_native = runner.invoke(
        app,
        [
            "build",
            str(MANIFESTS_DIR / "home-scale-01.yaml"),
            "--out",
            str(out_dir),
            "--dry-run",
        ],
    )
    assert res_native.exit_code == 0, res_native.output
    assert "idf.py" in res_native.output
    assert "esp32s3" in res_native.output

    res_docker = runner.invoke(
        app,
        [
            "build",
            str(MANIFESTS_DIR / "home-scale-01.yaml"),
            "--out",
            str(out_dir),
            "--docker",
            "--dry-run",
        ],
    )
    assert res_docker.exit_code == 0, res_docker.output
    assert "docker run" in res_docker.output
    assert "espressif/idf:v5.5.1" in res_docker.output
