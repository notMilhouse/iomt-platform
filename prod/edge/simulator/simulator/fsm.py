"""Six-state edge weigh-in finite state machine for the virtual scale client."""

from __future__ import annotations

import logging
import random
import time
import uuid
from collections.abc import Callable
from datetime import UTC, datetime
from typing import Protocol

import numpy as np
from face_core import ExtractionResult, FaceExtractionError

from simulator.config import SimulatorConfig
from simulator.models import (
    EdgeState,
    FailedAck,
    IomtIdentityAssertion,
    IomtMetricItem,
    IomtUnprofiledTelemetryPayload,
    ProfiledAck,
    UnprofiledMeasurementPayload,
    UnprofiledPayload,
    WeighInOutcome,
    format_utc_timestamp,
    parse_extra_metric,
)
from simulator.mqtt_client import MqttTransportProtocol

logger = logging.getLogger(__name__)


class FaceExtractorProtocol(Protocol):
    """Minimal face extractor contract satisfied by face_core.FaceExtractor."""

    def extract_from_bgr(
        self,
        image_bgr: np.ndarray,
        *,
        allow_largest_face: bool = False,
    ) -> ExtractionResult:
        """Extract an L2-normalized 512-d facial embedding from a BGR image."""
        ...


FrameProvider = Callable[[], np.ndarray]
StateChangeCallback = Callable[[EdgeState, str], None]


def generate_weight_kg(
    config: SimulatorConfig,
    rng: random.Random | None = None,
) -> float:
    """Return a stabilized weight in kg rounded to two decimal places."""
    if config.fixed_weight_kg is not None:
        return round(config.fixed_weight_kg, 2)
    generator = rng if rng is not None else random
    return round(generator.uniform(config.min_weight_kg, config.max_weight_kg), 2)


class EdgeWeighInFSM:
    """Executes the hardware-agnostic 6-state edge weigh-in lifecycle.

    States:
        IDLE -> MEASURING -> STABILIZED -> CAPTURING_FACE
        -> EXTRACTING_EMBEDDING -> AWAITING_ACK -> (CAPTURING_FACE retry or IDLE)
    """

    def __init__(
        self,
        config: SimulatorConfig,
        extractor: FaceExtractorProtocol,
        mqtt_client: MqttTransportProtocol,
        frame_provider: FrameProvider,
        *,
        on_state_change: StateChangeCallback | None = None,
        rng: random.Random | None = None,
        sleep_fn: Callable[[float], None] = time.sleep,
        clock_fn: Callable[[], float] = time.perf_counter,
        now_fn: Callable[[], datetime] | None = None,
    ) -> None:
        self._config = config
        self._extractor = extractor
        self._mqtt_client = mqtt_client
        self._frame_provider = frame_provider
        self._on_state_change = on_state_change
        self._rng = rng
        self._sleep_fn = sleep_fn
        self._clock_fn = clock_fn
        self._now_fn = now_fn if now_fn is not None else (lambda: datetime.now(UTC))
        self._state: EdgeState = EdgeState.IDLE

    @property
    def state(self) -> EdgeState:
        """Return the current FSM state."""
        return self._state

    def _transition(self, target: EdgeState, detail: str) -> None:
        self._state = target
        logger.debug("FSM -> %s: %s", target.value, detail)
        if self._on_state_change is not None:
            self._on_state_change(target, detail)

    def _elapsed_ms(self, started: float) -> int:
        return max(0, int(round((self._clock_fn() - started) * 1000)))

    def _build_unprofiled_payload(
        self,
        *,
        correlation_id: str,
        attempt: int,
        weight_kg: float,
        measured_at: str,
        extraction: ExtractionResult,
    ) -> UnprofiledPayload:
        embedding_list = [float(value) for value in extraction.embedding.tolist()]
        if self._config.protocol_mode == "iomt":
            metrics = [
                IomtMetricItem(type="WEIGHT_KG", value=weight_kg, unit="kg"),
                *(parse_extra_metric(spec) for spec in self._config.extra_metrics),
            ]
            return IomtUnprofiledTelemetryPayload(
                correlation_id=correlation_id,
                cluster_id=self._config.cluster_id,
                module_id=self._config.device_id,
                attempt=attempt,
                measured_at=measured_at,
                identity=IomtIdentityAssertion(
                    modality="face_embedding",
                    model_version=extraction.model_version,
                    vector=embedding_list,
                ),
                metrics=metrics,
            )

        return UnprofiledMeasurementPayload(
            correlation_id=correlation_id,
            device_id=self._config.device_id,
            attempt=attempt,
            weight_kg=weight_kg,
            measured_at=measured_at,
            model_version=extraction.model_version,
            embedding=embedding_list,
        )

    def run_weigh_in(self) -> WeighInOutcome:
        """Execute a complete weigh-in cycle including optional identification retries."""
        started = self._clock_fn()
        correlation_id = str(uuid.uuid4())
        last_bbox: tuple[int, int, int, int] | None = None

        try:
            self._transition(EdgeState.MEASURING, "Acquiring stabilized weight reading...")
            weight_kg = generate_weight_kg(self._config, self._rng)
            measured_at = format_utc_timestamp(self._now_fn())
            self._transition(
                EdgeState.STABILIZED,
                f"Weight stabilized at {weight_kg:.2f} kg",
            )

            max_retries = self._config.max_retries
            for attempt in range(1, max_retries + 1):
                self._transition(
                    EdgeState.CAPTURING_FACE,
                    f"Capturing face frame (attempt {attempt}/{max_retries})...",
                )
                try:
                    frame = self._frame_provider()
                except Exception as exc:
                    self._transition(EdgeState.IDLE, f"Frame capture failed: {exc}")
                    return WeighInOutcome(
                        status="extraction_error",
                        correlation_id=correlation_id,
                        weight_kg=weight_kg,
                        attempts=attempt,
                        elapsed_ms=self._elapsed_ms(started),
                        failure_reason="FRAME_CAPTURE_ERROR",
                        failure_message=str(exc),
                        last_bbox=last_bbox,
                    )

                self._transition(
                    EdgeState.EXTRACTING_EMBEDDING,
                    f"Extracting 512-d face embedding (attempt {attempt}/{max_retries})...",
                )
                try:
                    extraction = self._extractor.extract_from_bgr(
                        frame,
                        allow_largest_face=True,
                    )
                except FaceExtractionError as exc:
                    self._transition(EdgeState.IDLE, f"Extraction failed ({exc.code})")
                    return WeighInOutcome(
                        status="extraction_error",
                        correlation_id=correlation_id,
                        weight_kg=weight_kg,
                        attempts=attempt,
                        elapsed_ms=self._elapsed_ms(started),
                        failure_reason=exc.code,
                        failure_message=exc.detail,
                        last_bbox=last_bbox,
                    )

                last_bbox = extraction.face_bbox
                payload = self._build_unprofiled_payload(
                    correlation_id=correlation_id,
                    attempt=attempt,
                    weight_kg=weight_kg,
                    measured_at=measured_at,
                    extraction=extraction,
                )

                self._transition(
                    EdgeState.AWAITING_ACK,
                    f"Awaiting HubService confirmation (attempt {attempt}/{max_retries})...",
                )
                self._mqtt_client.publish_unprofiled(payload)
                ack = self._mqtt_client.wait_for_response(
                    correlation_id,
                    self._config.ack_timeout_seconds,
                )

                if isinstance(ack, ProfiledAck):
                    resolved_weight = ack.weight_kg if ack.weight_kg is not None else weight_kg
                    self._transition(
                        EdgeState.IDLE,
                        f"Matched {ack.profile_name} ({resolved_weight:.2f} kg)",
                    )
                    return WeighInOutcome(
                        status="profiled",
                        correlation_id=correlation_id,
                        weight_kg=resolved_weight,
                        attempts=attempt,
                        elapsed_ms=self._elapsed_ms(started),
                        profile_id=ack.profile_id,
                        profile_name=ack.profile_name,
                        measurement_id=ack.measurement_id,
                        cosine_distance=ack.cosine_distance,
                        last_bbox=last_bbox,
                    )

                if isinstance(ack, FailedAck):
                    if ack.retry_allowed and attempt < max_retries:
                        logger.info(
                            "Identification failed (%s) on attempt %d/%d; retrying in %.1fs",
                            ack.reason,
                            attempt,
                            max_retries,
                            self._config.retry_delay_seconds,
                        )
                        self._sleep_fn(self._config.retry_delay_seconds)
                        continue

                    self._transition(
                        EdgeState.IDLE,
                        f"Identification failed ({ack.reason})",
                    )
                    return WeighInOutcome(
                        status="failed",
                        correlation_id=correlation_id,
                        weight_kg=weight_kg,
                        attempts=attempt,
                        elapsed_ms=self._elapsed_ms(started),
                        failure_reason=ack.reason,
                        failure_message=ack.message,
                        best_distance=ack.best_distance,
                        last_bbox=last_bbox,
                    )

                self._transition(EdgeState.IDLE, "Confirmation timed out")
                return WeighInOutcome(
                    status="timeout",
                    correlation_id=correlation_id,
                    weight_kg=weight_kg,
                    attempts=attempt,
                    elapsed_ms=self._elapsed_ms(started),
                    failure_reason="ACK_TIMEOUT",
                    failure_message=(
                        f"No response received within {self._config.ack_timeout_seconds:.1f}s."
                    ),
                    last_bbox=last_bbox,
                )

            # Defensive fallback (unreachable because max_retries >= 1 returns in loop)
            self._transition(EdgeState.IDLE, "Retry limit reached")
            return WeighInOutcome(
                status="failed",
                correlation_id=correlation_id,
                weight_kg=weight_kg,
                attempts=max_retries,
                elapsed_ms=self._elapsed_ms(started),
                failure_reason="MAX_RETRIES_EXCEEDED",
                failure_message="Maximum identification attempts exceeded.",
                last_bbox=last_bbox,
            )
        finally:
            self._state = EdgeState.IDLE
