"""Unit tests for the Paho MQTT v5 SmartScaleMqttClient wrapper."""

from __future__ import annotations

import json
import threading
import time
from dataclasses import dataclass
from typing import Any

import paho.mqtt.client as mqtt
import pytest

from simulator.config import SimulatorConfig
from simulator.models import FailedAck, ProfiledAck, UnprofiledMeasurementPayload
from simulator.mqtt_client import SmartScaleMqttClient


@dataclass
class _FakePublishInfo:
    rc: int = mqtt.MQTT_ERR_SUCCESS
    waited: bool = False

    def wait_for_publish(self, timeout: float | None = None) -> None:
        self.waited = True


@dataclass
class _FakeMessage:
    topic: str
    payload: bytes


class FakePahoClient:
    """In-memory stub mirroring the Paho MQTT v5 Client surface used by SmartScaleMqttClient."""

    def __init__(self, *, connect_reason_code: int = 0, auto_connect: bool = True) -> None:
        self.connect_reason_code = connect_reason_code
        self.auto_connect = auto_connect
        self.credentials: tuple[str, str] | None = None
        self.reconnect_delay: tuple[int, int] | None = None
        self.will: dict[str, Any] | None = None
        self.subscriptions: list[Any] = []
        self.published: list[dict[str, Any]] = []
        self.loop_started = False
        self.loop_stopped = False
        self.disconnected = False
        self.on_connect: Any = None
        self.on_disconnect: Any = None
        self.on_message: Any = None

    def username_pw_set(self, username: str, password: str | None = None) -> None:
        self.credentials = (username, password or "")

    def reconnect_delay_set(self, min_delay: int = 1, max_delay: int = 120) -> None:
        self.reconnect_delay = (min_delay, max_delay)

    def will_set(
        self,
        topic: str,
        payload: str | bytes | None = None,
        qos: int = 0,
        retain: bool = False,
    ) -> None:
        self.will = {"topic": topic, "payload": payload, "qos": qos, "retain": retain}

    def connect(self, host: str, port: int, keepalive: int = 60) -> int:
        self.connect_args = (host, port, keepalive)
        return mqtt.MQTT_ERR_SUCCESS

    def loop_start(self) -> None:
        self.loop_started = True
        if self.auto_connect and self.on_connect is not None:
            self.on_connect(self, None, None, self.connect_reason_code, None)

    def loop_stop(self) -> None:
        self.loop_stopped = True

    def disconnect(self) -> int:
        self.disconnected = True
        return mqtt.MQTT_ERR_SUCCESS

    def subscribe(self, topic: Any) -> tuple[int, int]:
        self.subscriptions.append(topic)
        return (mqtt.MQTT_ERR_SUCCESS, 1)

    def publish(
        self,
        topic: str,
        payload: str | bytes | None = None,
        qos: int = 0,
        retain: bool = False,
    ) -> _FakePublishInfo:
        self.published.append(
            {"topic": topic, "payload": payload, "qos": qos, "retain": retain}
        )
        return _FakePublishInfo()


def _sample_unprofiled(correlation_id: str = "corr-123") -> UnprofiledMeasurementPayload:
    return UnprofiledMeasurementPayload(
        correlation_id=correlation_id,
        device_id="sim-webcam-01",
        attempt=1,
        weight_kg=78.65,
        measured_at="2026-11-28T20:15:30.120Z",
        model_version="buffalo_s:w600k_mbf:v1",
        embedding=[0.01] * 512,
    )


def test_client_configures_credentials_lwt_and_birth_status() -> None:
    config = SimulatorConfig(
        mqtt_host="broker.local",
        mqtt_port=1883,
        mqtt_username="sim-webcam-01",
        mqtt_password="secret",
        device_id="sim-webcam-01",
    )
    fake = FakePahoClient()
    client = SmartScaleMqttClient(config, client=fake)

    assert fake.credentials == ("sim-webcam-01", "secret")
    assert fake.reconnect_delay == (1, 30)
    assert fake.will is not None
    assert fake.will["topic"] == "smartscale/v1/devices/sim-webcam-01/status"
    assert fake.will["qos"] == 1
    assert fake.will["retain"] is True
    lwt_body = json.loads(fake.will["payload"])
    assert lwt_body["deviceId"] == "sim-webcam-01"
    assert lwt_body["deviceType"] == "simulator"
    assert lwt_body["status"] == "offline"

    client.connect(timeout=2.0)

    assert client.is_connected is True
    assert fake.subscriptions == [
        [
            ("smartscale/v1/devices/sim-webcam-01/measurements/profiled", 1),
            ("smartscale/v1/devices/sim-webcam-01/measurements/failed", 1),
        ]
    ]
    assert len(fake.published) == 1
    birth = fake.published[0]
    assert birth["topic"] == "smartscale/v1/devices/sim-webcam-01/status"
    assert birth["qos"] == 1
    assert birth["retain"] is True
    birth_body = json.loads(birth["payload"])
    assert birth_body["status"] == "online"
    assert birth_body["deviceType"] == "simulator"

    client.disconnect()
    assert client.is_connected is False
    assert fake.disconnected is True
    assert fake.loop_stopped is True
    offline = fake.published[-1]
    assert offline["topic"] == "smartscale/v1/devices/sim-webcam-01/status"
    assert offline["retain"] is True
    assert json.loads(offline["payload"])["status"] == "offline"


def test_connect_raises_on_broker_rejection() -> None:
    config = SimulatorConfig()
    fake = FakePahoClient(connect_reason_code=134)  # Bad user name or password
    client = SmartScaleMqttClient(config, client=fake)

    with pytest.raises(ConnectionError, match="rejected"):
        client.connect(timeout=1.0)

    assert fake.loop_stopped is True


def test_publish_unprofiled_uses_exact_topic_qos_and_json_contract() -> None:
    config = SimulatorConfig(device_id="sim-webcam-01")
    fake = FakePahoClient()
    client = SmartScaleMqttClient(config, client=fake)
    payload = _sample_unprofiled("8f14e45f-ea6e-4c9b-9a2e-7b2f6c1e2a10")

    client.publish_unprofiled(payload)

    assert len(fake.published) == 1
    pub = fake.published[0]
    assert pub["topic"] == "smartscale/v1/devices/sim-webcam-01/measurements/unprofiled"
    assert pub["qos"] == 1
    assert pub["retain"] is False
    body = json.loads(pub["payload"])
    assert body == {
        "schemaVersion": "1.0",
        "correlationId": "8f14e45f-ea6e-4c9b-9a2e-7b2f6c1e2a10",
        "deviceId": "sim-webcam-01",
        "attempt": 1,
        "weightKg": 78.65,
        "measuredAt": "2026-11-28T20:15:30.120Z",
        "modelVersion": "buffalo_s:w600k_mbf:v1",
        "embedding": [0.01] * 512,
    }


def test_thread_safe_profiled_ack_correlation_matching() -> None:
    config = SimulatorConfig(device_id="sim-webcam-01")
    fake = FakePahoClient()
    client = SmartScaleMqttClient(config, client=fake)
    corr_id = "corr-profiled-1"
    client.publish_unprofiled(_sample_unprofiled(corr_id))

    def deliver_messages() -> None:
        time.sleep(0.03)
        # Unrelated correlation ID should be ignored
        fake.on_message(
            fake,
            None,
            _FakeMessage(
                topic=client.profiled_topic,
                payload=json.dumps(
                    {
                        "schemaVersion": "1.0",
                        "correlationId": "other-corr",
                        "deviceId": "sim-webcam-01",
                        "measurementId": "m-other",
                        "profileId": "p-other",
                        "profileName": "Other",
                        "weightKg": 70.0,
                        "cosineDistance": 0.2,
                        "recordedAt": "2026-11-28T20:15:30.310Z",
                    }
                ).encode(),
            ),
        )
        # Matching correlation ID should unblock waiter
        fake.on_message(
            fake,
            None,
            _FakeMessage(
                topic=client.profiled_topic,
                payload=json.dumps(
                    {
                        "schemaVersion": "1.0",
                        "correlationId": corr_id,
                        "deviceId": "sim-webcam-01",
                        "measurementId": "m-1",
                        "profileId": "p-1",
                        "profileName": "Gabriel",
                        "weightKg": 78.65,
                        "cosineDistance": 0.241,
                        "recordedAt": "2026-11-28T20:15:30.310Z",
                    }
                ).encode(),
            ),
        )

    thread = threading.Thread(target=deliver_messages)
    thread.start()
    ack = client.wait_for_response(corr_id, timeout=2.0)
    thread.join(timeout=2.0)

    assert isinstance(ack, ProfiledAck)
    assert ack.correlation_id == corr_id
    assert ack.profile_name == "Gabriel"
    assert ack.cosine_distance == pytest.approx(0.241)


def test_immediate_failed_ack_delivery_before_wait_for_response() -> None:
    config = SimulatorConfig(device_id="sim-webcam-01")
    fake = FakePahoClient()
    client = SmartScaleMqttClient(config, client=fake)
    corr_id = "corr-failed-1"
    client.publish_unprofiled(_sample_unprofiled(corr_id))

    # Simulate broker delivering failed ack before wait_for_response is invoked
    fake.on_message(
        fake,
        None,
        _FakeMessage(
            topic=client.failed_topic,
            payload=json.dumps(
                {
                    "schemaVersion": "1.0",
                    "correlationId": corr_id,
                    "deviceId": "sim-webcam-01",
                    "reason": "NO_PROFILE_MATCH",
                    "message": "No profile matched",
                    "bestDistance": 0.612,
                    "retryAllowed": True,
                    "timestamp": "2026-11-28T20:15:30.280Z",
                }
            ).encode(),
        ),
    )

    ack = client.wait_for_response(corr_id, timeout=1.0)
    assert isinstance(ack, FailedAck)
    assert ack.reason == "NO_PROFILE_MATCH"
    assert ack.retry_allowed is True
    assert ack.best_distance == pytest.approx(0.612)


def test_wait_for_response_timeout_and_malformed_payload_resilience() -> None:
    config = SimulatorConfig(device_id="sim-webcam-01")
    fake = FakePahoClient()
    client = SmartScaleMqttClient(config, client=fake)
    corr_id = "corr-timeout-1"
    client.publish_unprofiled(_sample_unprofiled(corr_id))

    # Malformed JSON must not crash or unblock waiter
    fake.on_message(
        fake,
        None,
        _FakeMessage(topic=client.profiled_topic, payload=b"{not-valid-json"),
    )

    ack = client.wait_for_response(corr_id, timeout=0.05)
    assert ack is None
