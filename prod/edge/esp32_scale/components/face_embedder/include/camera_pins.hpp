#pragma once

#ifdef ESP_PLATFORM
#include "sdkconfig.h"
#endif

namespace smartscale {

/// Complete DVP camera pin assignment for ESP32-S3 camera modules.
struct CameraPinout {
    const char* board_name;
    int pwdn;
    int reset;
    int xclk;
    int siod;
    int sioc;
    int y9;
    int y8;
    int y7;
    int y6;
    int y5;
    int y4;
    int y3;
    int y2;
    int vsync;
    int href;
    int pclk;
};

/// Freenove ESP32-S3-WROOM-CAM pinout (all GPIOs outside Octal PSRAM 26-37).
inline constexpr CameraPinout kPinoutFreenoveS3Wroom = {
    "freenove_esp32s3_wroom",
    -1, -1,
    15, 4, 5,
    16, 17, 18, 12, 10, 8, 9, 11,
    6, 7, 13
};

/// Espressif ESP32-S3-EYE pinout.
inline constexpr CameraPinout kPinoutEsp32S3Eye = {
    "esp32s3_eye",
    -1, -1,
    15, 4, 5,
    16, 17, 18, 12, 10, 8, 9, 11,
    6, 7, 13
};

/// Seeed Studio XIAO ESP32S3 Sense pinout.
inline constexpr CameraPinout kPinoutXiaoS3Sense = {
    "xiao_esp32s3_sense",
    -1, -1,
    10, 40, 39,
    48, 11, 12, 14, 16, 18, 17, 15,
    38, 47, 13
};

/// Returns true if the pin is outside the Octal PSRAM/Flash reserved range (GPIO 26-37).
constexpr bool is_gpio_safe_for_octal_psram(int gpio) noexcept {
    return (gpio < 0) || (gpio < 26) || (gpio > 37);
}

/// Returns true if every configured pin in the pinout avoids the Octal PSRAM range.
constexpr bool is_pinout_safe_for_octal_psram(const CameraPinout& p) noexcept {
    return is_gpio_safe_for_octal_psram(p.pwdn) &&
           is_gpio_safe_for_octal_psram(p.reset) &&
           is_gpio_safe_for_octal_psram(p.xclk) &&
           is_gpio_safe_for_octal_psram(p.siod) &&
           is_gpio_safe_for_octal_psram(p.sioc) &&
           is_gpio_safe_for_octal_psram(p.y9) &&
           is_gpio_safe_for_octal_psram(p.y8) &&
           is_gpio_safe_for_octal_psram(p.y7) &&
           is_gpio_safe_for_octal_psram(p.y6) &&
           is_gpio_safe_for_octal_psram(p.y5) &&
           is_gpio_safe_for_octal_psram(p.y4) &&
           is_gpio_safe_for_octal_psram(p.y3) &&
           is_gpio_safe_for_octal_psram(p.y2) &&
           is_gpio_safe_for_octal_psram(p.vsync) &&
           is_gpio_safe_for_octal_psram(p.href) &&
           is_gpio_safe_for_octal_psram(p.pclk);
}

/// Returns the active Kconfig-selected camera pinout.
inline constexpr CameraPinout active_camera_pinout() noexcept {
#if defined(CONFIG_SCALE_CAMERA_BOARD_ESP32S3_EYE)
    return kPinoutEsp32S3Eye;
#elif defined(CONFIG_SCALE_CAMERA_BOARD_XIAO_S3_SENSE)
    return kPinoutXiaoS3Sense;
#elif defined(CONFIG_SCALE_CAMERA_BOARD_CUSTOM)
    return CameraPinout{
        "custom",
        CONFIG_SCALE_CAM_PIN_PWDN,
        CONFIG_SCALE_CAM_PIN_RESET,
        CONFIG_SCALE_CAM_PIN_XCLK,
        CONFIG_SCALE_CAM_PIN_SIOD,
        CONFIG_SCALE_CAM_PIN_SIOC,
        CONFIG_SCALE_CAM_PIN_Y9,
        CONFIG_SCALE_CAM_PIN_Y8,
        CONFIG_SCALE_CAM_PIN_Y7,
        CONFIG_SCALE_CAM_PIN_Y6,
        CONFIG_SCALE_CAM_PIN_Y5,
        CONFIG_SCALE_CAM_PIN_Y4,
        CONFIG_SCALE_CAM_PIN_Y3,
        CONFIG_SCALE_CAM_PIN_Y2,
        CONFIG_SCALE_CAM_PIN_VSYNC,
        CONFIG_SCALE_CAM_PIN_HREF,
        CONFIG_SCALE_CAM_PIN_PCLK
    };
#else
    return kPinoutFreenoveS3Wroom;
#endif
}

}  // namespace smartscale
