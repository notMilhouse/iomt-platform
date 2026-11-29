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
    .board_name = "freenove_esp32s3_wroom",
    .pwdn = -1,
    .reset = -1,
    .xclk = 15,
    .siod = 4,
    .sioc = 5,
    .y9 = 16,
    .y8 = 17,
    .y7 = 18,
    .y6 = 12,
    .y5 = 10,
    .y4 = 8,
    .y3 = 9,
    .y2 = 11,
    .vsync = 6,
    .href = 7,
    .pclk = 13,
};

/// Espressif ESP32-S3-EYE pinout.
inline constexpr CameraPinout kPinoutEsp32S3Eye = {
    .board_name = "esp32s3_eye",
    .pwdn = -1,
    .reset = -1,
    .xclk = 15,
    .siod = 4,
    .sioc = 5,
    .y9 = 16,
    .y8 = 17,
    .y7 = 18,
    .y6 = 12,
    .y5 = 10,
    .y4 = 8,
    .y3 = 9,
    .y2 = 11,
    .vsync = 6,
    .href = 7,
    .pclk = 13,
};

/// Seeed Studio XIAO ESP32S3 Sense pinout.
inline constexpr CameraPinout kPinoutXiaoS3Sense = {
    .board_name = "xiao_esp32s3_sense",
    .pwdn = -1,
    .reset = -1,
    .xclk = 10,
    .siod = 40,
    .sioc = 39,
    .y9 = 48,
    .y8 = 11,
    .y7 = 12,
    .y6 = 14,
    .y5 = 16,
    .y4 = 18,
    .y3 = 17,
    .y2 = 15,
    .vsync = 38,
    .href = 47,
    .pclk = 13,
};

/// Returns true if the pin is not in the Octal PSRAM/Flash reserved range (GPIO 26-37).
constexpr bool is_gpio_safe_for_octal_psram(int gpio) noexcept {
    return (gpio < 0) || (gpio < 26) || (gpio > 37);
}

/// Returns the active Kconfig-selected camera pinout.
inline constexpr CameraPinout active_camera_pinout() noexcept {
#if defined(CONFIG_SCALE_CAMERA_BOARD_ESP32S3_EYE)
    return kPinoutEsp32S3Eye;
#elif defined(CONFIG_SCALE_CAMERA_BOARD_XIAO_S3_SENSE)
    return kPinoutXiaoS3Sense;
#elif defined(CONFIG_SCALE_CAMERA_BOARD_CUSTOM)
    return CameraPinout{
        .board_name = "custom",
        .pwdn = CONFIG_SCALE_CAM_PIN_PWDN,
        .reset = CONFIG_SCALE_CAM_PIN_RESET,
        .xclk = CONFIG_SCALE_CAM_PIN_XCLK,
        .siod = CONFIG_SCALE_CAM_PIN_SIOD,
        .sioc = CONFIG_SCALE_CAM_PIN_SIOC,
        .y9 = CONFIG_SCALE_CAM_PIN_Y9,
        .y8 = CONFIG_SCALE_CAM_PIN_Y8,
        .y7 = CONFIG_SCALE_CAM_PIN_Y7,
        .y6 = CONFIG_SCALE_CAM_PIN_Y6,
        .y5 = CONFIG_SCALE_CAM_PIN_Y5,
        .y4 = CONFIG_SCALE_CAM_PIN_Y4,
        .y3 = CONFIG_SCALE_CAM_PIN_Y3,
        .y2 = CONFIG_SCALE_CAM_PIN_Y2,
        .vsync = CONFIG_SCALE_CAM_PIN_VSYNC,
        .href = CONFIG_SCALE_CAM_PIN_HREF,
        .pclk = CONFIG_SCALE_CAM_PIN_PCLK,
    };
#else
    return kPinoutFreenoveS3Wroom;
#endif
}

}  // namespace smartscale
