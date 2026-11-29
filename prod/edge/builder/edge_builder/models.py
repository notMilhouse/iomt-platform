"""Pydantic v2 models representing a declarative IoMT edge module manifest."""

from __future__ import annotations

from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field

from edge_builder.boards import BOARD_DEFAULT_CAMERA_PINOUT, ESP32S3_BOARDS

TargetBoard = Literal[
    "esp32s3_freenove_cam",
    "esp32s3_eye",
    "esp32s3_xiao_sense",
    "esp32s3_devkitc",
    "simulator_host",
]

TransportProtocol = Literal["mqtt5", "mqtt311"]
TransportContract = Literal["iomt/v1", "smartscale/v1"]

IdentityModality = Literal[
    "face_embedding",
    "fingerprint_template",
    "rfid_badge",
    "manual_pin",
]

IdentityEngine = Literal[
    "esp_dl_mobilefacenet",
    "face_core_insightface",
    "r503_uart_fingerprint",
    "rc522_spi_rfid",
    "pn532_i2c_nfc",
    "keypad_pin",
]

CameraPinout = Literal[
    "freenove_esp32s3_wroom",
    "esp32s3_eye",
    "xiao_esp32s3_sense",
]

SensorDriver = Literal[
    "hx711_scale",
    "max30102_spo2",
    "mlx90614_temp",
    "omron_ble_bp",
    "glucometer_ble",
]

HealthMetricType = Literal[
    "WEIGHT_KG",
    "BMI",
    "BODY_FAT_PCT",
    "BP_SYS_MMHG",
    "BP_DIA_MMHG",
    "GLUCOSE_MG_DL",
    "SPO2_PCT",
    "HEART_RATE_BPM",
    "TEMP_C",
]


class TransportConfig(BaseModel):
    model_config = ConfigDict(populate_by_name=True, extra="forbid")

    protocol: TransportProtocol
    contract: TransportContract = "iomt/v1"
    tls: bool
    broker_uri: str = Field(alias="brokerUri")
    ca_cert_path: str | None = Field(default=None, alias="caCertPath")
    qos: Literal[0, 1] = 1
    keepalive_seconds: int = Field(default=60, alias="keepaliveSeconds", ge=10, le=300)


class FallbackBusConfig(BaseModel):
    model_config = ConfigDict(populate_by_name=True, extra="forbid")

    type: Literal["spi", "i2c", "uart"] | None = None
    cs_gpio: int | None = Field(default=None, alias="csGpio", ge=0, le=48)
    sck_gpio: int | None = Field(default=None, alias="sckGpio", ge=0, le=48)
    mosi_gpio: int | None = Field(default=None, alias="mosiGpio", ge=0, le=48)
    miso_gpio: int | None = Field(default=None, alias="misoGpio", ge=0, le=48)
    rst_gpio: int | None = Field(default=None, alias="rstGpio", ge=0, le=48)
    sda_gpio: int | None = Field(default=None, alias="sdaGpio", ge=0, le=48)
    scl_gpio: int | None = Field(default=None, alias="sclGpio", ge=0, le=48)
    i2c_address: str | None = Field(default=None, alias="i2cAddress")


class FallbackIdentityConfig(BaseModel):
    model_config = ConfigDict(populate_by_name=True, extra="forbid")

    modality: IdentityModality
    engine: IdentityEngine
    bus: FallbackBusConfig | None = None


class IdentityConfig(BaseModel):
    model_config = ConfigDict(populate_by_name=True, extra="forbid")

    modality: IdentityModality
    engine: IdentityEngine | None = None
    model_version: str | None = Field(default=None, alias="modelVersion")
    camera_pinout: CameraPinout | None = Field(default=None, alias="cameraPinout")
    max_retries: int = Field(default=3, alias="maxRetries", ge=1, le=10)
    fallback: FallbackIdentityConfig | None = None


class SensorConfig(BaseModel):
    model_config = ConfigDict(populate_by_name=True, extra="allow")

    driver: SensorDriver
    metrics: list[HealthMetricType] | None = None
    dout_gpio: int | None = Field(default=None, alias="doutGpio", ge=0, le=48)
    sck_gpio: int | None = Field(default=None, alias="sckGpio", ge=0, le=48)
    sda_gpio: int | None = Field(default=None, alias="sdaGpio", ge=0, le=48)
    scl_gpio: int | None = Field(default=None, alias="sclGpio", ge=0, le=48)
    i2c_address: str | None = Field(default=None, alias="i2cAddress")
    sampling_rate_hz: float | None = Field(default=None, alias="samplingRateHz", gt=0)
    stabilization_tolerance_kg: float | None = Field(default=None, alias="stabilizationToleranceKg", gt=0)
    stabilization_samples: int | None = Field(default=None, alias="stabilizationSamples", ge=1)


class FeedbackConfig(BaseModel):
    model_config = ConfigDict(populate_by_name=True, extra="forbid")

    status_led_gpio: int | None = Field(default=None, alias="statusLedGpio", ge=0, le=48)
    buzzer_gpio: int | None = Field(default=None, alias="buzzerGpio", ge=0, le=48)
    enroll_button_gpio: int | None = Field(default=None, alias="enrollButtonGpio", ge=0, le=48)


class ModuleManifest(BaseModel):
    model_config = ConfigDict(populate_by_name=True, extra="forbid")

    schema_version: Literal["1.0"] = Field(default="1.0", alias="schemaVersion")
    cluster_id: str = Field(alias="clusterId")
    module_id: str = Field(alias="moduleId")
    display_name: str | None = Field(default=None, alias="displayName")
    target_board: TargetBoard = Field(alias="targetBoard")
    transport: TransportConfig
    identity: IdentityConfig
    sensors: list[SensorConfig] = Field(min_length=1)
    feedback: FeedbackConfig | None = None

    @property
    def is_esp32s3(self) -> bool:
        return self.target_board in ESP32S3_BOARDS

    def effective_camera_pinout(self) -> str | None:
        if self.identity.camera_pinout is not None:
            return self.identity.camera_pinout
        if self.identity.modality == "face_embedding":
            return BOARD_DEFAULT_CAMERA_PINOUT.get(self.target_board)
        return None

    def find_hx711_sensor(self) -> SensorConfig | None:
        for sensor in self.sensors:
            if sensor.driver == "hx711_scale":
                return sensor
        return None

    def all_metrics(self) -> list[str]:
        seen: list[str] = []
        for sensor in self.sensors:
            for metric in sensor.metrics or []:
                if metric not in seen:
                    seen.append(metric)
        return seen

    def to_manifest_dict(self) -> dict[str, Any]:
        return self.model_dump(by_alias=True, exclude_none=True)
