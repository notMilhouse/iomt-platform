"""Typed MQTT contract schemas, FSM states, and weigh-in outcome models."""

from __future__ import annotations

import math
from dataclasses import dataclass
from datetime import UTC, datetime
from enum import StrEnum
from typing import Literal

from pydantic import AliasChoices, BaseModel, ConfigDict, Field, field_validator, model_validator

SCHEMA_VERSION: str = "1.0"
IOMT_SCHEMA_VERSION: str = "2.0"
EMBEDDING_DIMENSION: int = 512
DEVICE_TYPE: str = "simulator"
FIRMWARE_VERSION: str = "sim-1.0.0"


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


class IomtIdentityAssertion(BaseModel):
    """Pluggable identity assertion carried inside an iomt/v1 telemetry envelope."""

    model_config = ConfigDict(populate_by_name=True)

    modality: str = Field(default="face_embedding", min_length=1)
    model_version: str = Field(alias="modelVersion", min_length=1)
    vector: list[float]

    @model_validator(mode="after")
    def _validate_face_embedding_dimension(self) -> IomtIdentityAssertion:
        if self.modality == "face_embedding" and len(self.vector) != EMBEDDING_DIMENSION:
            raise ValueError(
                f"Expected {EMBEDDING_DIMENSION}-dimensional face_embedding vector, "
                f"got {len(self.vector)}."
            )
        return self


class IomtMetricItem(BaseModel):
    """Single typed health metric reading carried in an iomt/v1 telemetry envelope."""

    model_config = ConfigDict(populate_by_name=True)

    type: str = Field(min_length=1)
    value: float
    unit: str = Field(min_length=1)

    @field_validator("value")
    @classmethod
    def _validate_finite_value(cls, value: float) -> float:
        if not math.isfinite(value):
            raise ValueError(f"Metric value must be finite, got {value}.")
        return value


def parse_extra_metric(spec: str) -> IomtMetricItem:
    """Parse a CLI/config extra metric specification in TYPE:VALUE:UNIT format."""
    parts = spec.split(":")
    if len(parts) != 3:
        raise ValueError(
            f"Invalid extra metric '{spec}'. Expected TYPE:VALUE:UNIT (e.g. SPO2_PCT:98.5:%)."
        )
    metric_type = parts[0].strip().upper()
    raw_value = parts[1].strip()
    unit = parts[2].strip()
    if not metric_type or not raw_value or not unit:
        raise ValueError(
            f"Invalid extra metric '{spec}'. TYPE, VALUE, and UNIT must all be non-empty."
        )
    try:
        numeric_value = float(raw_value)
    except ValueError as exc:
        raise ValueError(
            f"Invalid numeric value '{raw_value}' in extra metric '{spec}'."
        ) from exc
    return IomtMetricItem(type=metric_type, value=numeric_value, unit=unit)


class IomtUnprofiledTelemetryPayload(BaseModel):
    """MQTT payload published to iomt/v1 cluster module telemetry/unprofiled topics."""

    model_config = ConfigDict(populate_by_name=True)

    schema_version: str = Field(default=IOMT_SCHEMA_VERSION, alias="schemaVersion")
    correlation_id: str = Field(alias="correlationId")
    cluster_id: str = Field(alias="clusterId", min_length=1)
    module_id: str = Field(alias="moduleId", min_length=1)
    attempt: int = Field(ge=1)
    measured_at: str = Field(alias="measuredAt")
    identity: IomtIdentityAssertion
    metrics: list[IomtMetricItem] = Field(min_length=1)

    def to_mqtt_json(self) -> str:
        """Serialize using camelCase contract field names."""
        return self.model_dump_json(by_alias=True)


UnprofiledPayload = UnprofiledMeasurementPayload | IomtUnprofiledTelemetryPayload


class ProfiledAck(BaseModel):
    """MQTT payload received on profiled confirmation topics (smartscale/v1 & iomt/v1)."""

    model_config = ConfigDict(populate_by_name=True, extra="ignore")

    schema_version: str = Field(default=SCHEMA_VERSION, alias="schemaVersion")
    correlation_id: str = Field(alias="correlationId")
    device_id: str = Field(
        validation_alias=AliasChoices("deviceId", "moduleId", "device_id"),
        serialization_alias="deviceId",
    )
    measurement_id: str | None = Field(default=None, alias="measurementId")
    profile_id: str = Field(alias="profileId")
    profile_name: str = Field(alias="profileName")
    weight_kg: float | None = Field(default=None, alias="weightKg")
    cosine_distance: float | None = Field(default=None, alias="cosineDistance")
    recorded_at: str = Field(alias="recordedAt")


class FailedAck(BaseModel):
    """MQTT payload received on failure notification topics (smartscale/v1 & iomt/v1)."""

    model_config = ConfigDict(populate_by_name=True, extra="ignore")

    schema_version: str = Field(default=SCHEMA_VERSION, alias="schemaVersion")
    correlation_id: str = Field(alias="correlationId")
    device_id: str = Field(
        validation_alias=AliasChoices("deviceId", "moduleId", "device_id"),
        serialization_alias="deviceId",
    )
    reason: str
    message: str = ""
    best_distance: float | None = Field(default=None, alias="bestDistance")
    retry_allowed: bool = Field(alias="retryAllowed")
    timestamp: str


class DeviceStatusPayload(BaseModel):
    """MQTT presence payload published to smartscale/v1/devices/{deviceId}/status."""

    model_config = ConfigDict(populate_by_name=True)

    device_id: str = Field(alias="deviceId")
    device_type: str = Field(default=DEVICE_TYPE, alias="deviceType")
    firmware_version: str = Field(default=FIRMWARE_VERSION, alias="firmwareVersion")
    status: Literal["online", "offline"]
    timestamp: str = Field(default_factory=format_utc_timestamp)

    def to_mqtt_json(self) -> str:
        """Serialize using camelCase contract field names."""
        return self.model_dump_json(by_alias=True)


class IomtStatusPayload(BaseModel):
    """MQTT presence payload published to iomt/v1/clusters/{clusterId}/modules/{moduleId}/status."""

    model_config = ConfigDict(populate_by_name=True)

    cluster_id: str = Field(alias="clusterId", min_length=1)
    module_id: str = Field(alias="moduleId", min_length=1)
    device_type: str = Field(default=DEVICE_TYPE, alias="deviceType")
    firmware_version: str = Field(default=FIRMWARE_VERSION, alias="firmwareVersion")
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
