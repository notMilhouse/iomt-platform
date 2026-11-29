"""Unit tests for the edge weigh-in FSM, weight generation, and retry behavior."""

from __future__ import annotations

import json
import random
import uuid
from datetime import UTC, datetime

import numpy as np
import pytest
from face_core import MODEL_VERSION, ExtractionResult, NoFaceDetectedError
from pydantic import ValidationError

from simulator.config import SimulatorConfig
from simulator.fsm import EdgeWeighInFSM, generate_weight_kg
from simulator.models import (
    EdgeState,
    FailedAck,
    IomtUnprofiledTelemetryPayload,
    ProfiledAck,
    UnprofiledPayload,
    parse_extra_metric,
)


def _unit_embedding(seed: int = 1) -> np.ndarray:
    rng = np.random.default_rng(seed)
    vec = rng.normal(size=512).astype(np.float32)
    return (vec / np.linalg.norm(vec)).astype(np.float32)


def _dummy_frame(value: int = 128) -> np.ndarray:
    return np.full((240, 320, 3), value, dtype=np.uint8)


class FakeExtractor:
    """Configurable test double for face_core.FaceExtractor."""

    def __init__(self, responses: list[ExtractionResult | Exception]) -> None:
        self._responses = list(responses)
        self.calls: list[tuple[np.ndarray, bool]] = []

    def extract_from_bgr(
        self,
        image_bgr: np.ndarray,
        *,
        allow_largest_face: bool = False,
    ) -> ExtractionResult:
        self.calls.append((image_bgr, allow_largest_face))
        item = self._responses.pop(0)
        if isinstance(item, Exception):
            raise item
        return item


class FakeMqttTransport:
    """In-memory MQTT transport double recording published payloads and returning queued acks."""

    def __init__(self, responses: list[ProfiledAck | FailedAck | None]) -> None:
        self._responses = list(responses)
        self.published: list[UnprofiledPayload] = []
        self.wait_calls: list[tuple[str, float]] = []

    def publish_unprofiled(self, payload: UnprofiledPayload) -> None:
        self.published.append(payload)

    def wait_for_response(
        self,
        correlation_id: str,
        timeout: float,
    ) -> ProfiledAck | FailedAck | None:
        self.wait_calls.append((correlation_id, timeout))
        return self._responses.pop(0)


def _extraction_result(seed: int = 1) -> ExtractionResult:
    return ExtractionResult(
        embedding=_unit_embedding(seed),
        dimension=512,
        model_version=MODEL_VERSION,
        detection_confidence=0.95,
        face_bbox=(80, 40, 220, 200),
        processing_time_ms=42,
    )


def test_weight_generation_respects_default_bounds_and_two_decimals() -> None:
    config = SimulatorConfig()
    rng = random.Random(42)

    samples = [generate_weight_kg(config, rng) for _ in range(250)]

    assert all(70.00 <= value <= 90.00 for value in samples)
    assert all(round(value, 2) == value for value in samples)
    assert len(set(samples)) > 50


def test_weight_generation_fixed_weight_override() -> None:
    config = SimulatorConfig(fixed_weight_kg=78.654)

    assert generate_weight_kg(config) == 78.65


def test_config_rejects_inverted_weight_bounds() -> None:
    with pytest.raises(ValidationError):
        SimulatorConfig(min_weight_kg=95.0, max_weight_kg=70.0)


def test_fsm_happy_path_profiled_on_attempt_one() -> None:
    config = SimulatorConfig(
        device_id="sim-webcam-01",
        fixed_weight_kg=78.65,
        ack_timeout_seconds=10.0,
    )
    extractor = FakeExtractor([_extraction_result(1)])
    frame_calls = 0

    def frame_provider() -> np.ndarray:
        nonlocal frame_calls
        frame_calls += 1
        return _dummy_frame(frame_calls)

    captured_ack = ProfiledAck(
        schemaVersion="1.0",
        correlationId="placeholder",
        deviceId="sim-webcam-01",
        measurementId="c3d4e5f6-1111-4222-8333-444455556666",
        profileId="a1b2c3d4-0000-4000-8000-000000000001",
        profileName="Gabriel",
        weightKg=78.65,
        cosineDistance=0.241,
        recordedAt="2026-11-28T20:15:30.310Z",
    )
    transport = FakeMqttTransport([captured_ack])
    transitions: list[EdgeState] = []

    fsm = EdgeWeighInFSM(
        config=config,
        extractor=extractor,
        mqtt_client=transport,
        frame_provider=frame_provider,
        on_state_change=lambda state, _detail: transitions.append(state),
        now_fn=lambda: datetime(2026, 11, 28, 20, 15, 30, 120000, tzinfo=UTC),
    )

    outcome = fsm.run_weigh_in()

    assert outcome.is_success
    assert outcome.status == "profiled"
    assert outcome.profile_name == "Gabriel"
    assert outcome.profile_id == "a1b2c3d4-0000-4000-8000-000000000001"
    assert outcome.measurement_id == "c3d4e5f6-1111-4222-8333-444455556666"
    assert outcome.weight_kg == 78.65
    assert outcome.cosine_distance == pytest.approx(0.241)
    assert outcome.attempts == 1
    assert fsm.state == EdgeState.IDLE

    assert transitions == [
        EdgeState.MEASURING,
        EdgeState.STABILIZED,
        EdgeState.CAPTURING_FACE,
        EdgeState.EXTRACTING_EMBEDDING,
        EdgeState.AWAITING_ACK,
        EdgeState.IDLE,
    ]

    assert frame_calls == 1
    assert len(extractor.calls) == 1
    assert extractor.calls[0][1] is True  # allow_largest_face=True

    assert len(transport.published) == 1
    wire = json.loads(transport.published[0].to_mqtt_json())
    assert set(wire.keys()) == {
        "schemaVersion",
        "correlationId",
        "deviceId",
        "attempt",
        "weightKg",
        "measuredAt",
        "modelVersion",
        "embedding",
    }
    assert wire["schemaVersion"] == "1.0"
    uuid.UUID(wire["correlationId"])
    assert wire["correlationId"] == outcome.correlation_id
    assert wire["deviceId"] == "sim-webcam-01"
    assert wire["attempt"] == 1
    assert wire["weightKg"] == 78.65
    assert wire["measuredAt"] == "2026-11-28T20:15:30.120Z"
    assert wire["modelVersion"] == MODEL_VERSION
    assert len(wire["embedding"]) == 512


def test_fsm_retries_on_retryable_failure_and_succeeds_on_attempt_two() -> None:
    config = SimulatorConfig(
        device_id="sim-webcam-01",
        fixed_weight_kg=81.20,
        max_retries=3,
        retry_delay_seconds=1.0,
    )
    extractor = FakeExtractor([_extraction_result(1), _extraction_result(2)])
    frames_captured: list[int] = []

    def frame_provider() -> np.ndarray:
        idx = len(frames_captured) + 1
        frames_captured.append(idx)
        return _dummy_frame(idx * 20)

    transport = FakeMqttTransport(
        [
            FailedAck(
                schemaVersion="1.0",
                correlationId="corr",
                deviceId="sim-webcam-01",
                reason="NO_PROFILE_MATCH",
                message="No match within threshold",
                bestDistance=0.612,
                retryAllowed=True,
                timestamp="2026-11-28T20:15:30.280Z",
            ),
            ProfiledAck(
                schemaVersion="1.0",
                correlationId="corr",
                deviceId="sim-webcam-01",
                measurementId="m-2",
                profileId="p-1",
                profileName="Alice",
                weightKg=81.20,
                cosineDistance=0.195,
                recordedAt="2026-11-28T20:15:31.500Z",
            ),
        ]
    )
    sleeps: list[float] = []

    fsm = EdgeWeighInFSM(
        config=config,
        extractor=extractor,
        mqtt_client=transport,
        frame_provider=frame_provider,
        sleep_fn=sleeps.append,
    )

    outcome = fsm.run_weigh_in()

    assert outcome.is_success
    assert outcome.status == "profiled"
    assert outcome.profile_name == "Alice"
    assert outcome.attempts == 2
    assert sleeps == [1.0]
    assert frames_captured == [1, 2]
    assert len(transport.published) == 2
    assert transport.published[0].correlation_id == transport.published[1].correlation_id
    assert transport.published[0].attempt == 1
    assert transport.published[1].attempt == 2
    assert transport.published[0].weight_kg == transport.published[1].weight_kg == 81.20
    assert fsm.state == EdgeState.IDLE


def test_fsm_stops_after_max_retries_exhausted() -> None:
    config = SimulatorConfig(max_retries=3, retry_delay_seconds=0.5, fixed_weight_kg=75.0)
    extractor = FakeExtractor(
        [_extraction_result(1), _extraction_result(2), _extraction_result(3)]
    )
    failed = FailedAck(
        schemaVersion="1.0",
        correlationId="corr",
        deviceId="sim-webcam-01",
        reason="NO_PROFILE_MATCH",
        message="No enrolled profile matched",
        bestDistance=0.58,
        retryAllowed=True,
        timestamp="2026-11-28T20:15:30.280Z",
    )
    transport = FakeMqttTransport([failed, failed, failed])
    sleeps: list[float] = []

    fsm = EdgeWeighInFSM(
        config=config,
        extractor=extractor,
        mqtt_client=transport,
        frame_provider=_dummy_frame,
        sleep_fn=sleeps.append,
    )

    outcome = fsm.run_weigh_in()

    assert not outcome.is_success
    assert outcome.status == "failed"
    assert outcome.attempts == 3
    assert outcome.failure_reason == "NO_PROFILE_MATCH"
    assert outcome.best_distance == pytest.approx(0.58)
    assert sleeps == [0.5, 0.5]
    assert [p.attempt for p in transport.published] == [1, 2, 3]
    assert len({p.correlation_id for p in transport.published}) == 1
    assert fsm.state == EdgeState.IDLE


def test_fsm_stops_immediately_when_retry_not_allowed() -> None:
    config = SimulatorConfig(max_retries=3, retry_delay_seconds=1.0, fixed_weight_kg=74.5)
    extractor = FakeExtractor([_extraction_result(1)])
    transport = FakeMqttTransport(
        [
            FailedAck(
                schemaVersion="1.0",
                correlationId="corr",
                deviceId="sim-webcam-01",
                reason="MODEL_VERSION_MISMATCH",
                message="Unsupported model version",
                bestDistance=None,
                retryAllowed=False,
                timestamp="2026-11-28T20:15:30.280Z",
            )
        ]
    )
    sleeps: list[float] = []

    fsm = EdgeWeighInFSM(
        config=config,
        extractor=extractor,
        mqtt_client=transport,
        frame_provider=_dummy_frame,
        sleep_fn=sleeps.append,
    )

    outcome = fsm.run_weigh_in()

    assert outcome.status == "failed"
    assert outcome.attempts == 1
    assert outcome.failure_reason == "MODEL_VERSION_MISMATCH"
    assert sleeps == []
    assert len(transport.published) == 1
    assert fsm.state == EdgeState.IDLE


def test_fsm_handles_ack_timeout() -> None:
    config = SimulatorConfig(ack_timeout_seconds=10.0, fixed_weight_kg=80.0)
    extractor = FakeExtractor([_extraction_result(1)])
    transport = FakeMqttTransport([None])

    fsm = EdgeWeighInFSM(
        config=config,
        extractor=extractor,
        mqtt_client=transport,
        frame_provider=_dummy_frame,
    )

    outcome = fsm.run_weigh_in()

    assert not outcome.is_success
    assert outcome.status == "timeout"
    assert outcome.failure_reason == "ACK_TIMEOUT"
    assert outcome.attempts == 1
    assert transport.wait_calls[0][1] == 10.0
    assert fsm.state == EdgeState.IDLE


def test_fsm_handles_no_face_detected_error_cleanly() -> None:
    config = SimulatorConfig(fixed_weight_kg=72.34)
    extractor = FakeExtractor(
        [NoFaceDetectedError("No face with sufficient confidence was detected.")]
    )
    transport = FakeMqttTransport([])

    fsm = EdgeWeighInFSM(
        config=config,
        extractor=extractor,
        mqtt_client=transport,
        frame_provider=_dummy_frame,
    )

    outcome = fsm.run_weigh_in()

    assert not outcome.is_success
    assert outcome.status == "extraction_error"
    assert outcome.failure_reason == "NO_FACE_DETECTED"
    assert outcome.attempts == 1
    assert transport.published == []
    assert fsm.state == EdgeState.IDLE


def test_fsm_handles_frame_provider_error_cleanly() -> None:
    config = SimulatorConfig(fixed_weight_kg=72.34)
    extractor = FakeExtractor([])
    transport = FakeMqttTransport([])

    def broken_camera() -> np.ndarray:
        raise RuntimeError("Camera disconnected")

    fsm = EdgeWeighInFSM(
        config=config,
        extractor=extractor,
        mqtt_client=transport,
        frame_provider=broken_camera,
    )

    outcome = fsm.run_weigh_in()

    assert outcome.status == "extraction_error"
    assert outcome.failure_reason == "FRAME_CAPTURE_ERROR"
    assert "Camera disconnected" in (outcome.failure_message or "")
    assert transport.published == []
    assert fsm.state == EdgeState.IDLE


def test_cli_resolve_config_layers_flags_over_env(monkeypatch: pytest.MonkeyPatch) -> None:
    from simulator.cli import build_argument_parser, resolve_config

    monkeypatch.setenv("MQTT_HOST", "env-broker.local")
    monkeypatch.setenv("MQTT_PORT", "1884")
    monkeypatch.setenv("MQTT_DEVICE_PASS", "env-secret")

    parser = build_argument_parser()
    args = parser.parse_args(
        [
            "--broker-host",
            "cli-broker.local",
            "--weight",
            "82.5",
            "--max-retries",
            "2",
            "--headless",
        ]
    )
    config = resolve_config(args)

    assert config.mqtt_host == "cli-broker.local"
    assert config.mqtt_port == 1884
    assert config.mqtt_password == "env-secret"
    assert config.fixed_weight_kg == 82.5
    assert config.max_retries == 2
    assert args.headless is True


def test_parse_extra_metric_valid_and_invalid_specs() -> None:
    spo2 = parse_extra_metric("spo2_pct:98.5:%")
    assert spo2.type == "SPO2_PCT"
    assert spo2.value == pytest.approx(98.5)
    assert spo2.unit == "%"

    temp = parse_extra_metric("TEMP_C:36.6:C")
    assert temp.type == "TEMP_C"
    assert temp.value == pytest.approx(36.6)
    assert temp.unit == "C"

    invalid_specs = (
        "SPO2_PCT:98.5",
        "SPO2_PCT:notanumber:%",
        ":98.5:%",
        "SPO2_PCT:98.5:",
        "A:nan:%",
    )
    for bad_spec in invalid_specs:
        with pytest.raises(ValueError):
            parse_extra_metric(bad_spec)


def test_config_rejects_malformed_extra_metric() -> None:
    with pytest.raises(ValidationError):
        SimulatorConfig(extra_metrics=["INVALID_SPEC"])


def test_cli_resolve_config_supports_iomt_cluster_extra_metrics_and_tls(tmp_path) -> None:
    from simulator.cli import build_argument_parser, resolve_config

    ca_file = tmp_path / "ca.crt"
    ca_file.write_text("dummy-ca")

    parser = build_argument_parser()
    args = parser.parse_args(
        [
            "--protocol",
            "iomt",
            "--cluster-id",
            "clinic-triage-a",
            "--tls-ca-cert",
            str(ca_file),
            "--broker-port",
            "8883",
            "--extra-metric",
            "SPO2_PCT:98.5:%",
            "--extra-metric",
            "TEMP_C:36.7:C",
        ]
    )
    config = resolve_config(args)

    assert config.protocol_mode == "iomt"
    assert config.cluster_id == "clinic-triage-a"
    assert config.tls_ca_cert == ca_file
    assert config.mqtt_port == 8883
    assert config.extra_metrics == ["SPO2_PCT:98.5:%", "TEMP_C:36.7:C"]


def test_fsm_iomt_protocol_publishes_v2_envelope_with_extra_metrics() -> None:
    config = SimulatorConfig(
        device_id="sim-triage-01",
        protocol_mode="iomt",
        cluster_id="clinic-triage-a",
        fixed_weight_kg=78.65,
        extra_metrics=["SPO2_PCT:98.5:%", "TEMP_C:36.6:C"],
    )
    extractor = FakeExtractor([_extraction_result(7)])
    ack = ProfiledAck(
        schemaVersion="2.0",
        correlationId="corr-iomt",
        moduleId="sim-triage-01",
        measurementId="m-iomt-1",
        profileId="p-iomt-1",
        profileName="Gabriel",
        weightKg=78.65,
        cosineDistance=0.18,
        recordedAt="2026-11-28T20:15:30.310Z",
    )
    transport = FakeMqttTransport([ack])

    fsm = EdgeWeighInFSM(
        config=config,
        extractor=extractor,
        mqtt_client=transport,
        frame_provider=_dummy_frame,
        now_fn=lambda: datetime(2026, 11, 28, 20, 15, 30, 120000, tzinfo=UTC),
    )

    outcome = fsm.run_weigh_in()

    assert outcome.is_success
    assert outcome.profile_name == "Gabriel"
    assert outcome.weight_kg == 78.65
    assert len(transport.published) == 1
    payload = transport.published[0]
    assert isinstance(payload, IomtUnprofiledTelemetryPayload)

    wire = json.loads(payload.to_mqtt_json())
    assert wire["schemaVersion"] == "2.0"
    assert wire["clusterId"] == "clinic-triage-a"
    assert wire["moduleId"] == "sim-triage-01"
    assert wire["attempt"] == 1
    assert wire["measuredAt"] == "2026-11-28T20:15:30.120Z"
    assert wire["identity"]["modality"] == "face_embedding"
    assert wire["identity"]["modelVersion"] == MODEL_VERSION
    assert len(wire["identity"]["vector"]) == 512
    assert wire["metrics"] == [
        {"type": "WEIGHT_KG", "value": 78.65, "unit": "kg"},
        {"type": "SPO2_PCT", "value": 98.5, "unit": "%"},
        {"type": "TEMP_C", "value": 36.6, "unit": "C"},
    ]


