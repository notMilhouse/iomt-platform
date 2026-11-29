"""Runtime configuration for the Smart Scale & IoMT Edge Client."""

from __future__ import annotations

from pathlib import Path
from typing import Any, Literal

from pydantic import AliasChoices, Field, field_validator, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict

from simulator.models import parse_extra_metric

ProtocolMode = Literal["smartscale", "iomt"]


class SimulatorConfig(BaseSettings):
    """Configuration loaded from environment variables, .env files, and CLI overrides."""

    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
        populate_by_name=True,
    )

    mqtt_host: str = Field(
        default="localhost",
        validation_alias=AliasChoices("MQTT_HOST", "mqtt_host"),
    )
    mqtt_port: int = Field(
        default=1883,
        ge=1,
        le=65535,
        validation_alias=AliasChoices("MQTT_PORT", "mqtt_port"),
    )
    mqtt_username: str = Field(
        default="sim-webcam-01",
        validation_alias=AliasChoices("MQTT_USERNAME", "MQTT_DEVICE_USER", "mqtt_username"),
    )
    mqtt_password: str = Field(
        default="dev_device_pass",
        validation_alias=AliasChoices("MQTT_PASSWORD", "MQTT_DEVICE_PASS", "mqtt_password"),
    )
    device_id: str = Field(
        default="sim-webcam-01",
        min_length=1,
        validation_alias=AliasChoices("DEVICE_ID", "device_id"),
    )
    protocol_mode: ProtocolMode = Field(
        default="smartscale",
        validation_alias=AliasChoices("PROTOCOL_MODE", "MQTT_PROTOCOL_MODE", "protocol_mode"),
    )
    cluster_id: str = Field(
        default="home-main",
        min_length=1,
        validation_alias=AliasChoices("CLUSTER_ID", "cluster_id"),
    )
    tls_ca_cert: Path | None = Field(
        default=None,
        validation_alias=AliasChoices("TLS_CA_CERT", "MQTT_TLS_CA_CERT", "tls_ca_cert"),
    )
    extra_metrics: list[str] = Field(
        default_factory=list,
        validation_alias=AliasChoices("EXTRA_METRICS", "extra_metrics"),
    )
    camera_index: int = Field(
        default=0,
        ge=0,
        validation_alias=AliasChoices("CAMERA_INDEX", "camera_index"),
    )
    min_weight_kg: float = Field(
        default=70.0,
        gt=0.0,
        validation_alias=AliasChoices("MIN_WEIGHT_KG", "min_weight_kg"),
    )
    max_weight_kg: float = Field(
        default=90.0,
        gt=0.0,
        validation_alias=AliasChoices("MAX_WEIGHT_KG", "max_weight_kg"),
    )
    fixed_weight_kg: float | None = Field(
        default=None,
        gt=0.0,
        validation_alias=AliasChoices("FIXED_WEIGHT_KG", "fixed_weight_kg"),
    )
    max_retries: int = Field(
        default=3,
        ge=1,
        validation_alias=AliasChoices("MAX_RETRIES", "max_retries"),
    )
    ack_timeout_seconds: float = Field(
        default=10.0,
        gt=0.0,
        validation_alias=AliasChoices("ACK_TIMEOUT_SECONDS", "ack_timeout_seconds"),
    )
    retry_delay_seconds: float = Field(
        default=1.0,
        ge=0.0,
        validation_alias=AliasChoices("RETRY_DELAY_SECONDS", "retry_delay_seconds"),
    )

    @field_validator("extra_metrics")
    @classmethod
    def _validate_extra_metrics(cls, values: list[str]) -> list[str]:
        for spec in values:
            parse_extra_metric(spec)
        return values

    @model_validator(mode="after")
    def _validate_weight_bounds(self) -> SimulatorConfig:
        if self.min_weight_kg > self.max_weight_kg:
            raise ValueError(
                f"min_weight_kg ({self.min_weight_kg}) must be <= max_weight_kg "
                f"({self.max_weight_kg})."
            )
        return self

    @classmethod
    def from_env_and_overrides(
        cls,
        *,
        env_file: Path | str | None = None,
        overrides: dict[str, Any] | None = None,
    ) -> SimulatorConfig:
        """Build configuration from environment/.env with optional non-None CLI overrides."""
        settings_kwargs: dict[str, Any] = {}
        if env_file is not None:
            settings_kwargs["_env_file"] = env_file
        base = cls(**settings_kwargs)
        if not overrides:
            return base
        filtered = {key: value for key, value in overrides.items() if value is not None}
        if not filtered:
            return base
        merged = base.model_dump()
        merged.update(filtered)
        return cls.model_validate(merged)
