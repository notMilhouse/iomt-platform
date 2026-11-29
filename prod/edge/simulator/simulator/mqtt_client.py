"""MQTT v5 transport client implementing the smartscale/v1 edge contract."""

from __future__ import annotations

import logging
import threading
from dataclasses import dataclass, field
from typing import Any, Protocol

import paho.mqtt.client as mqtt
from pydantic import ValidationError

from simulator.config import SimulatorConfig
from simulator.models import (
    DeviceStatusPayload,
    FailedAck,
    ProfiledAck,
    UnprofiledMeasurementPayload,
    format_utc_timestamp,
)

logger = logging.getLogger(__name__)

TOPIC_NAMESPACE: str = "smartscale/v1/devices"
AckResponse = ProfiledAck | FailedAck


class MqttTransportProtocol(Protocol):
    """Minimal transport interface consumed by the edge weigh-in FSM."""

    def publish_unprofiled(self, payload: UnprofiledMeasurementPayload) -> None:
        """Publish an unprofiled measurement event with QoS 1."""
        ...

    def wait_for_response(self, correlation_id: str, timeout: float) -> AckResponse | None:
        """Block until a matching profiled/failed ack arrives or timeout elapses."""
        ...


@dataclass(slots=True)
class _PendingAck:
    event: threading.Event = field(default_factory=threading.Event)
    response: AckResponse | None = None


class SmartScaleMqttClient:
    """Thread-safe Paho MQTT v5 client for a virtual smart scale edge node."""

    def __init__(
        self,
        config: SimulatorConfig,
        *,
        client: Any | None = None,
    ) -> None:
        self._config = config
        self._device_id = config.device_id
        self._lock = threading.Lock()
        self._pending: dict[str, _PendingAck] = {}
        self._connected_event = threading.Event()
        self._connect_error: str | None = None
        self._is_connected = False

        self._client = client if client is not None else self._build_paho_client()
        self._configure_client()

    @property
    def device_id(self) -> str:
        """Return the configured edge device identifier."""
        return self._device_id

    @property
    def unprofiled_topic(self) -> str:
        """Topic for publishing unprofiled measurements."""
        return f"{TOPIC_NAMESPACE}/{self._device_id}/measurements/unprofiled"

    @property
    def profiled_topic(self) -> str:
        """Topic for receiving matched measurement confirmations."""
        return f"{TOPIC_NAMESPACE}/{self._device_id}/measurements/profiled"

    @property
    def failed_topic(self) -> str:
        """Topic for receiving identification failure notifications."""
        return f"{TOPIC_NAMESPACE}/{self._device_id}/measurements/failed"

    @property
    def status_topic(self) -> str:
        """Retained topic for online presence and Last Will & Testament."""
        return f"{TOPIC_NAMESPACE}/{self._device_id}/status"

    @property
    def is_connected(self) -> bool:
        """Return True when the broker connection is currently established."""
        return self._is_connected

    def _build_paho_client(self) -> mqtt.Client:
        return mqtt.Client(
            callback_api_version=mqtt.CallbackAPIVersion.VERSION2,
            client_id=self._device_id,
            protocol=mqtt.MQTTv5,
        )

    def _configure_client(self) -> None:
        self._client.username_pw_set(self._config.mqtt_username, self._config.mqtt_password)
        self._client.reconnect_delay_set(min_delay=1, max_delay=30)

        lwt_payload = DeviceStatusPayload(
            device_id=self._device_id,
            device_type="simulator",
            status="offline",
            timestamp=format_utc_timestamp(),
        ).to_mqtt_json()
        self._client.will_set(
            self.status_topic,
            payload=lwt_payload,
            qos=1,
            retain=True,
        )

        self._client.on_connect = self._on_connect
        self._client.on_disconnect = self._on_disconnect
        self._client.on_message = self._on_message

    def connect(self, timeout: float = 10.0) -> None:
        """Connect to the MQTT broker and wait until subscribed and online."""
        self._connected_event.clear()
        self._connect_error = None

        logger.info(
            "Connecting to MQTT broker %s:%d as device '%s'",
            self._config.mqtt_host,
            self._config.mqtt_port,
            self._device_id,
        )
        self._client.connect(self._config.mqtt_host, self._config.mqtt_port, keepalive=60)
        self._client.loop_start()

        if not self._connected_event.wait(timeout=timeout):
            self._client.loop_stop()
            raise TimeoutError(
                f"Timed out after {timeout:.1f}s connecting to MQTT broker "
                f"{self._config.mqtt_host}:{self._config.mqtt_port}."
            )

        if self._connect_error is not None:
            self._client.loop_stop()
            raise ConnectionError(self._connect_error)

    def disconnect(self) -> None:
        """Publish an offline presence status and cleanly disconnect from the broker."""
        try:
            if self._is_connected:
                offline_payload = DeviceStatusPayload(
                    device_id=self._device_id,
                    device_type="simulator",
                    status="offline",
                    timestamp=format_utc_timestamp(),
                ).to_mqtt_json()
                info = self._client.publish(
                    self.status_topic,
                    payload=offline_payload,
                    qos=1,
                    retain=True,
                )
                wait_fn = getattr(info, "wait_for_publish", None)
                if callable(wait_fn):
                    wait_fn(timeout=2.0)
        except Exception:
            logger.debug("Ignoring error while publishing graceful offline status", exc_info=True)
        finally:
            self._is_connected = False
            try:
                self._client.disconnect()
            finally:
                self._client.loop_stop()

    def __enter__(self) -> SmartScaleMqttClient:
        self.connect()
        return self

    def __exit__(self, exc_type: Any, exc_val: Any, exc_tb: Any) -> None:
        self.disconnect()

    def publish_unprofiled(self, payload: UnprofiledMeasurementPayload) -> None:
        """Register correlation slot and publish an unprofiled measurement (QoS 1)."""
        pending = _PendingAck()
        with self._lock:
            self._pending[payload.correlation_id] = pending

        encoded = payload.to_mqtt_json()
        info = self._client.publish(
            self.unprofiled_topic,
            payload=encoded,
            qos=1,
            retain=False,
        )
        rc = getattr(info, "rc", mqtt.MQTT_ERR_SUCCESS)
        if rc != mqtt.MQTT_ERR_SUCCESS:
            with self._lock:
                if self._pending.get(payload.correlation_id) is pending:
                    del self._pending[payload.correlation_id]
            raise RuntimeError(
                f"Failed to publish unprofiled measurement (MQTT rc={rc})."
            )

        logger.info(
            "Published unprofiled measurement correlationId=%s attempt=%d weightKg=%.2f",
            payload.correlation_id,
            payload.attempt,
            payload.weight_kg,
        )

    def wait_for_response(self, correlation_id: str, timeout: float) -> AckResponse | None:
        """Wait up to ``timeout`` seconds for a matching profiled or failed acknowledgement."""
        with self._lock:
            pending = self._pending.get(correlation_id)
            if pending is None:
                pending = _PendingAck()
                self._pending[correlation_id] = pending

        signaled = pending.event.wait(timeout=timeout)
        with self._lock:
            if self._pending.get(correlation_id) is pending:
                del self._pending[correlation_id]

        if not signaled:
            return None
        return pending.response

    def _on_connect(
        self,
        client: Any,
        userdata: Any,
        flags: Any,
        reason_code: Any,
        properties: Any = None,
    ) -> None:
        is_failure = bool(getattr(reason_code, "is_failure", False))
        if not is_failure and isinstance(reason_code, int) and reason_code != 0:
            is_failure = True

        if is_failure:
            self._is_connected = False
            self._connect_error = f"MQTT broker rejected connection: {reason_code}"
            logger.error("%s", self._connect_error)
            self._connected_event.set()
            return

        self._is_connected = True
        self._connect_error = None
        client.subscribe([(self.profiled_topic, 1), (self.failed_topic, 1)])

        birth_payload = DeviceStatusPayload(
            device_id=self._device_id,
            device_type="simulator",
            status="online",
            timestamp=format_utc_timestamp(),
        ).to_mqtt_json()
        client.publish(self.status_topic, payload=birth_payload, qos=1, retain=True)
        logger.info("Connected to MQTT broker and subscribed to device ack topics.")
        self._connected_event.set()

    def _on_disconnect(
        self,
        client: Any,
        userdata: Any,
        disconnect_flags: Any,
        reason_code: Any,
        properties: Any = None,
    ) -> None:
        self._is_connected = False
        logger.info("Disconnected from MQTT broker (reason=%s).", reason_code)

    def _on_message(self, client: Any, userdata: Any, msg: Any) -> None:
        topic = getattr(msg, "topic", "")
        raw_payload = getattr(msg, "payload", b"")
        if isinstance(raw_payload, bytes):
            text = raw_payload.decode("utf-8", errors="replace")
        else:
            text = str(raw_payload)

        parsed: AckResponse
        try:
            if topic == self.profiled_topic:
                parsed = ProfiledAck.model_validate_json(text)
            elif topic == self.failed_topic:
                parsed = FailedAck.model_validate_json(text)
            else:
                logger.debug("Ignoring message on unexpected topic '%s'", topic)
                return
        except ValidationError as exc:
            logger.warning("Failed to parse MQTT ack on topic '%s': %s", topic, exc)
            return

        with self._lock:
            pending = self._pending.get(parsed.correlation_id)
            if pending is not None:
                pending.response = parsed
                pending.event.set()
            else:
                logger.debug(
                    "Received ack for non-pending correlationId=%s on topic '%s'",
                    parsed.correlation_id,
                    topic,
                )
