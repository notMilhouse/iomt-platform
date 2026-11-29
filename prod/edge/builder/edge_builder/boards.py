"""ESP32-S3 hardware constraints, camera DVP pin maps, and Kconfig symbol mappings."""

from __future__ import annotations

ESP32S3_MIN_GPIO: int = 0
ESP32S3_MAX_GPIO: int = 48

# Octal PSRAM and SPI Flash bus pins on ESP32-S3 modules (strictly unavailable).
ESP32S3_PSRAM_FLASH_GPIOS: frozenset[int] = frozenset(range(26, 38))

# ESP32-S3 boot/voltage strapping pins that must not be driven by sensor/bus peripherals.
ESP32S3_STRAPPING_GPIOS: dict[int, str] = {
    0: "BOOT / SPI boot mode strap",
    3: "JTAG signal source strap",
    45: "VDD_SPI voltage strap",
    46: "BOOT / ROM log control strap",
}

# Native USB-Serial-JTAG / USB-OTG pins (usable only if USB-Serial-JTAG is disabled).
ESP32S3_USB_OTG_GPIOS: frozenset[int] = frozenset({19, 20})

ESP32S3_BOARDS: frozenset[str] = frozenset(
    {
        "esp32s3_freenove_cam",
        "esp32s3_eye",
        "esp32s3_xiao_sense",
        "esp32s3_devkitc",
    }
)

# Verified DVP camera bus GPIOs per supported ESP32-S3 camera board preset.
CAMERA_PINOUTS: dict[str, dict[int, str]] = {
    "freenove_esp32s3_wroom": {
        4: "CAM_SIOD",
        5: "CAM_SIOC",
        6: "CAM_VSYNC",
        7: "CAM_HREF",
        8: "CAM_D2 (Y4)",
        9: "CAM_D1 (Y3)",
        10: "CAM_D3 (Y5)",
        11: "CAM_D0 (Y2)",
        12: "CAM_D4 (Y6)",
        13: "CAM_PCLK",
        15: "CAM_XCLK",
        16: "CAM_D7 (Y9)",
        17: "CAM_D6 (Y8)",
        18: "CAM_D5 (Y7)",
    },
    "esp32s3_eye": {
        4: "CAM_SIOD",
        5: "CAM_SIOC",
        6: "CAM_VSYNC",
        7: "CAM_HREF",
        8: "CAM_D2 (Y4)",
        9: "CAM_D1 (Y3)",
        10: "CAM_D3 (Y5)",
        11: "CAM_D0 (Y2)",
        12: "CAM_D4 (Y6)",
        13: "CAM_PCLK",
        15: "CAM_XCLK",
        16: "CAM_D7 (Y9)",
        17: "CAM_D6 (Y8)",
        18: "CAM_D5 (Y7)",
    },
    "xiao_esp32s3_sense": {
        10: "CAM_XCLK",
        11: "CAM_D6 (Y8)",
        12: "CAM_D5 (Y7)",
        13: "CAM_PCLK",
        14: "CAM_D4 (Y6)",
        15: "CAM_D0 (Y2)",
        16: "CAM_D3 (Y5)",
        17: "CAM_D1 (Y3)",
        18: "CAM_D2 (Y4)",
        38: "CAM_VSYNC",
        39: "CAM_SIOC",
        40: "CAM_SIOD",
        47: "CAM_HREF",
        48: "CAM_D7 (Y9)",
    },
}

BOARD_DEFAULT_CAMERA_PINOUT: dict[str, str | None] = {
    "esp32s3_freenove_cam": "freenove_esp32s3_wroom",
    "esp32s3_eye": "esp32s3_eye",
    "esp32s3_xiao_sense": "xiao_esp32s3_sense",
    "esp32s3_devkitc": None,
    "simulator_host": None,
}

CAMERA_PINOUT_KCONFIG_SYMBOLS: dict[str, str] = {
    "freenove_esp32s3_wroom": "CONFIG_SCALE_CAMERA_BOARD_FREENOVE_S3_WROOM",
    "esp32s3_eye": "CONFIG_SCALE_CAMERA_BOARD_ESP32S3_EYE",
    "xiao_esp32s3_sense": "CONFIG_SCALE_CAMERA_BOARD_XIAO_S3_SENSE",
}

CUSTOM_CAMERA_BOARD_KCONFIG_SYMBOL: str = "CONFIG_SCALE_CAMERA_BOARD_CUSTOM"

ALL_CAMERA_BOARD_KCONFIG_SYMBOLS: tuple[str, ...] = (
    "CONFIG_SCALE_CAMERA_BOARD_FREENOVE_S3_WROOM",
    "CONFIG_SCALE_CAMERA_BOARD_ESP32S3_EYE",
    "CONFIG_SCALE_CAMERA_BOARD_XIAO_S3_SENSE",
    "CONFIG_SCALE_CAMERA_BOARD_CUSTOM",
)
