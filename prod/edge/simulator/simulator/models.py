"""Typed MQTT contract schemas, FSM states, and weigh-in outcome models."""

from __future__ import annotations

from dataclasses import dataclass
from datetime import UTC, datetime
from enum import StrEnum
from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator

SCHEMA_VERSION: str = "1.0"
EMBEDDING_DIMENSION: int = 512


def format_utc_timestamp(dt: datetime | None = None) -> str:
    """Format a datetime as UTC ISO-8601 with millisecond precision and trailing 'Z'."""
    value = dt if dt is not None else datetime.now(UTC)
    if value.tzinfo is None:
        value = value.replace(tzinfo=UTC)
    else:
        value = value.astimezone(UTC)
    return value.isoformat(timespec="milliseconds").replace("+00:00", "Z")


class EdgeState(StrEnum):
    """Hardware-agnostic 6-state finite state machine for edge scale nodes."""

    IDLE = "IDLE"
    MEASURING = "MEASURING"
    STABILIZED = "STABILIZED"
    CAPTURING_FACE = "CAPTURING_FACE"
    EXTRACTING_EMBEDDING = "EXTRACTING_EMBEDDING"
    AWAITING_ACK = "AWAITING_ACK"


class UnprofiledMeasurementPayload(BaseModel):
    """MQTT payload published to smartscale/v1/devices/{deviceId}/measurements/unprofiled."""

    model_config = ConfigDict(populate_by_name=True)

    schema_version: str = Field(default=SCHEMA_VERSION, alias="schemaVersion")
    correlation_id: str = Field(alias="correlationId")
    device_id: str = Field(alias="deviceId")
    attempt: int = Field(ge=1)
    weight_kg: float = Field(gt=0.0, alias="weightKg")
    measured_at: str = Field(alias="measuredAt")
    model_version: str = Field(alias="modelVersion")
    embedding: list[float]

    @field_validator("embedding")
    @classmethod
    def _validate_embedding_dimension(cls, value: list[float]) -> list[float]:
        if len(value) != EMBEDDING_DIMENSION:
            raise ValueError(
                f"Expected {EMBEDDING_DIMENSION}-dimensional embedding, got {len(value)}."
            )
        return value

    def to_mqtt_json(self) -> str:
        """Serialize using camelCase contract field names."""
        return self.model_dump_json(by_alias=True)


class ProfiledAck(BaseModel):
    """MQTT payload received on smartscale/v1/devices/{deviceId}/measurements/profiled."""

    model_config = ConfigDict(populate_by_name=True, extra="ignore")

    schema_version: str = Field(default=SCHEMA_VERSION, alias="schemaVersion")
    correlation_id: str = Field(alias="correlationId")
    device_id: str = Field(alias="deviceId")
    measurement_id: str = Field(alias="measurementId")
    profile_id: str = Field(alias="profileId")
    profile_name: str = Field(alias="profileName")
    weight_kg: float = Field(alias="weightKg")
    cosine_distance: float = Field(alias="cosineDistance")
    recorded_at: str = Field(alias="recordedAt")


class FailedAck(BaseModel):
    """MQTT payload received on smartscale/v1/devices/{deviceId}/measurements/failed."""

    model_config = ConfigDict(populate_by_name=True, extra="ignore")

    schema_version: str = Field(default=SCHEMA_VERSION, alias="schemaVersion")
    correlation_id: str = Field(alias="correlationId")
    device_id: str = Field(alias="deviceId")
    reason: str
    message: str = ""
    best_distance: float | None = Field(default=None, alias="bestDistance")
    retry_allowed: bool = Field(alias="retryAllowed")
    timestamp: str


class DeviceStatusPayload(BaseModel):
    """MQTT presence payload published to smartscale/v1/devices/{deviceId}/status."""

    model_config = ConfigDict(populate_by_name=True)

    device_id: str = Field(alias="deviceId")
    device_type: str = Field(default="simulator", alias="deviceType")
    status: Literal["online", "offline"]
    timestamp: str = Field(default_factory=format_utc_timestamp)

    def to_mqtt_json(self) -> str:
        """Serialize using camelCase contract field names."""
        return self.model_dump_json(by_alias=True)


@dataclass(frozen=True, slots=True)
class WeighInOutcome:
    """Structured result of a single edge weigh-in session."""

    status: Literal["profiled", "failed", "timeout", "extraction_error"]
    correlation_id: str
    weight_kg: float
    attempts: int
    elapsed_ms: int
    profile_id: str | None = None
    profile_name: str | None = None
    measurement_id: str | None = None
    cosine_distance: float | None = None
    failure_reason: str | None = None
    failure_message: str | None = None
    best_distance: float | None = None
    last_bbox: tuple[int, int, int, int] | None = None

    @property
    def is_success(self) -> bool:
        """Return True when the measurement was matched and persisted."""
        return self.status == "profiled"
