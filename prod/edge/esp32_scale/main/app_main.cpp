#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>

#include "driver/gpio.h"
#include "esp_heap_caps.h"
#include "esp_log.h"
#include "esp_random.h"
#include "esp_system.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "nvs_flash.h"
#include "sdkconfig.h"

#include "camera_pins.hpp"
#include "face_embedder.hpp"
#include "fsm.hpp"
#include "net_mqtt.hpp"
#include "protocol_codec.hpp"
#include "scale_sensor.hpp"

namespace {

constexpr const char* kTag = "app_main";
constexpr const char* kFirmwareVersion = "1.0.0";

struct AppContext {
    smartscale::ScaleSensor scale;
    smartscale::FaceEmbedder embedder;
    smartscale::NetMqttClient net;
    smartscale::EdgeFsm* fsm = nullptr;
    volatile bool calibration_busy = false;
};

AppContext g_ctx;

std::string generate_uuid_v4() {
    uint8_t bytes[16] = {};
    esp_fill_random(bytes, sizeof(bytes));
    bytes[6] = static_cast<uint8_t>((bytes[6] & 0x0FU) | 0x40U);
    bytes[8] = static_cast<uint8_t>((bytes[8] & 0x3FU) | 0x80U);

    char buf[40] = {};
    std::snprintf(
        buf,
        sizeof(buf),
        "%02x%02x%02x%02x-%02x%02x-%02x%02x-%02x%02x-%02x%02x%02x%02x%02x%02x",
        bytes[0], bytes[1], bytes[2], bytes[3],
        bytes[4], bytes[5],
        bytes[6], bytes[7],
        bytes[8], bytes[9],
        bytes[10], bytes[11], bytes[12], bytes[13], bytes[14], bytes[15]);
    return std::string(buf);
}

void init_nvs() {
    esp_err_t err = nvs_flash_init();
    if (err == ESP_ERR_NVS_NO_FREE_PAGES || err == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        ESP_ERROR_CHECK(nvs_flash_erase());
        err = nvs_flash_init();
    }
    ESP_ERROR_CHECK(err);
}

void configure_output_gpio(int gpio_num) {
    if (gpio_num < 0) {
        return;
    }
    gpio_config_t cfg = {};
    cfg.pin_bit_mask = (1ULL << static_cast<unsigned>(gpio_num));
    cfg.mode = GPIO_MODE_OUTPUT;
    cfg.pull_up_en = GPIO_PULLUP_DISABLE;
    cfg.pull_down_en = GPIO_PULLDOWN_DISABLE;
    cfg.intr_type = GPIO_INTR_DISABLE;
    gpio_config(&cfg);
    gpio_set_level(static_cast<gpio_num_t>(gpio_num), 0);
}

void init_feedback_gpios() {
    configure_output_gpio(CONFIG_SCALE_STATUS_LED_GPIO);
    configure_output_gpio(CONFIG_SCALE_BUZZER_GPIO);
}

void pulse_gpio(int gpio_num, int count, uint32_t on_ms, uint32_t off_ms) {
    if (gpio_num < 0) {
        return;
    }
    const auto pin = static_cast<gpio_num_t>(gpio_num);
    for (int i = 0; i < count; ++i) {
        gpio_set_level(pin, 1);
        vTaskDelay(pdMS_TO_TICKS(on_ms));
        gpio_set_level(pin, 0);
        if (i + 1 < count) {
            vTaskDelay(pdMS_TO_TICKS(off_ms));
        }
    }
}

void handle_feedback_event(smartscale::FeedbackEvent ev) {
    switch (ev) {
        case smartscale::FeedbackEvent::kWeighingStarted:
            pulse_gpio(CONFIG_SCALE_STATUS_LED_GPIO, 1, 80, 0);
            break;
        case smartscale::FeedbackEvent::kWeightStabilized:
            pulse_gpio(CONFIG_SCALE_BUZZER_GPIO, 1, 60, 0);
            pulse_gpio(CONFIG_SCALE_STATUS_LED_GPIO, 1, 120, 0);
            break;
        case smartscale::FeedbackEvent::kMatchSuccess:
            pulse_gpio(CONFIG_SCALE_BUZZER_GPIO, 2, 80, 60);
            pulse_gpio(CONFIG_SCALE_STATUS_LED_GPIO, 2, 150, 80);
            break;
        case smartscale::FeedbackEvent::kRetryPrompt:
            pulse_gpio(CONFIG_SCALE_BUZZER_GPIO, 1, 150, 0);
            pulse_gpio(CONFIG_SCALE_STATUS_LED_GPIO, 3, 70, 70);
            break;
        case smartscale::FeedbackEvent::kMatchFailed:
            pulse_gpio(CONFIG_SCALE_BUZZER_GPIO, 3, 220, 100);
            pulse_gpio(CONFIG_SCALE_STATUS_LED_GPIO, 1, 600, 0);
            break;
    }
}

void weigh_in_task(void* /*arg*/) {
    ESP_LOGI(kTag, "Weigh-in task started (10 Hz HX711 polling)");
    while (true) {
        if (g_ctx.calibration_busy) {
            vTaskDelay(pdMS_TO_TICKS(100));
            continue;
        }

        double weight_kg = 0.0;
        if (g_ctx.scale.read_filtered_kg(weight_kg) && g_ctx.fsm != nullptr) {
            const auto outcome = g_ctx.fsm->on_weight_sample(weight_kg);
            if (outcome.has_value()) {
                if (outcome->matched) {
                    ESP_LOGI(kTag,
                             "Measurement registered: id=%s profile=%s (%s) weight=%.2f kg dist=%.4f attempts=%d",
                             outcome->measurement_id.c_str(),
                             outcome->profile_name.c_str(),
                             outcome->profile_id.c_str(),
                             outcome->weight_kg,
                             outcome->cosine_distance,
                             outcome->attempts_used);
                } else {
                    ESP_LOGW(kTag,
                             "Measurement unprofiled: weight=%.2f kg reason=%s attempts=%d",
                             outcome->weight_kg,
                             outcome->failure_reason.c_str(),
                             outcome->attempts_used);
                }
            }
        }

        vTaskDelay(pdMS_TO_TICKS(100));
    }
}

void print_console_help() {
    std::printf(
        "\nESP32-S3 Smart Scale Console (v%s)\n"
        "Commands:\n"
        "  help          - Show this help message\n"
        "  status        - Show calibration, network, heap, and FSM state\n"
        "  tare          - Zero-load calibration (empty scale) and save to NVS\n"
        "  cal <kg>      - Span calibration with known reference weight (e.g. 'cal 10.0')\n"
        "  reset_cal     - Erase stored calibration from NVS\n"
        "  reboot        - Restart the ESP32-S3\n\n",
        kFirmwareVersion);
}

void print_status() {
    const auto& cal = g_ctx.scale.calibration();
    const std::size_t free_internal = heap_caps_get_free_size(MALLOC_CAP_INTERNAL);
    const std::size_t free_psram = heap_caps_get_free_size(MALLOC_CAP_SPIRAM);
    std::printf(
        "Status:\n"
        "  FSM State   : %s\n"
        "  Calibrated  : %s (tare=%ld, factor=%.4f counts/kg)\n"
        "  Wi-Fi       : %s\n"
        "  SNTP UTC    : %s (%s)\n"
        "  MQTT v5     : %s (%s)\n"
        "  Free Heap   : internal=%u B, psram=%u B\n",
        g_ctx.fsm ? smartscale::fsm_state_name(g_ctx.fsm->state()) : "UNINIT",
        g_ctx.scale.is_calibrated() ? "yes" : "no",
        static_cast<long>(cal.tare_offset),
        cal.scale_factor,
        g_ctx.net.is_wifi_connected() ? "connected" : "disconnected",
        g_ctx.net.format_utc_iso8601().c_str(),
        g_ctx.net.is_time_synced() ? "synced" : "unsynced",
        g_ctx.net.is_mqtt_connected() ? "connected" : "disconnected",
        g_ctx.net.config().mqtt_broker_uri.c_str(),
        static_cast<unsigned>(free_internal),
        static_cast<unsigned>(free_psram));
}

void serial_console_task(void* /*arg*/) {
    std::string line;
    line.reserve(128);
    print_console_help();

    while (true) {
        const int ch = std::getchar();
        if (ch == EOF) {
            vTaskDelay(pdMS_TO_TICKS(50));
            continue;
        }
        if (ch == '\r' || ch == '\n') {
            if (line.empty()) {
                continue;
            }

            if (line == "help") {
                print_console_help();
            } else if (line == "status") {
                print_status();
            } else if (line == "tare") {
                g_ctx.calibration_busy = true;
                const bool ok = g_ctx.scale.calibrate_zero();
                g_ctx.calibration_busy = false;
                std::printf("Zero calibration %s\n", ok ? "SUCCEEDED" : "FAILED");
            } else if (line.rfind("cal ", 0) == 0) {
                const double ref_kg = std::strtod(line.c_str() + 4, nullptr);
                if (ref_kg > 0.0) {
                    g_ctx.calibration_busy = true;
                    const bool ok = g_ctx.scale.calibrate_span(ref_kg);
                    g_ctx.calibration_busy = false;
                    std::printf("Span calibration (%.2f kg) %s\n", ref_kg, ok ? "SUCCEEDED" : "FAILED");
                } else {
                    std::printf("Usage: cal <positive_weight_kg>\n");
                }
            } else if (line == "reset_cal") {
                g_ctx.calibration_busy = true;
                const bool ok = g_ctx.scale.erase_calibration_in_nvs();
                g_ctx.calibration_busy = false;
                std::printf("Calibration reset %s\n", ok ? "SUCCEEDED" : "FAILED");
            } else if (line == "reboot") {
                std::printf("Rebooting...\n");
                vTaskDelay(pdMS_TO_TICKS(100));
                esp_restart();
            } else {
                std::printf("Unknown command '%s'. Type 'help'.\n", line.c_str());
            }

            line.clear();
        } else if (line.size() < 120) {
            line.push_back(static_cast<char>(ch));
        }
    }
}

}  // namespace

extern "C" void app_main(void) {
    ESP_LOGI(kTag, "Booting ESP32-S3 Smart Scale Firmware v%s", kFirmwareVersion);

    init_nvs();
    init_feedback_gpios();

    // 1. Initialize Wi-Fi station, SNTP UTC sync, and MQTT v5 client.
    smartscale::NetMqttConfig net_cfg;
    net_cfg.wifi_ssid = CONFIG_SCALE_WIFI_SSID;
    net_cfg.wifi_password = CONFIG_SCALE_WIFI_PASSWORD;
    net_cfg.mqtt_broker_uri = CONFIG_SCALE_MQTT_BROKER_URI;
    net_cfg.mqtt_client_id = CONFIG_SCALE_MQTT_CLIENT_ID;
    net_cfg.mqtt_username = CONFIG_SCALE_MQTT_USERNAME;
    net_cfg.mqtt_password = CONFIG_SCALE_MQTT_PASSWORD;
    net_cfg.sntp_server = CONFIG_SCALE_SNTP_SERVER;
    g_ctx.net.start(net_cfg);

    // 2. Initialize HX711 scale sensor and apply startup auto-tare if empty scale is steady.
    smartscale::ScaleSensorConfig scale_cfg;
    scale_cfg.dout_gpio = CONFIG_SCALE_HX711_DOUT_GPIO;
    scale_cfg.sck_gpio = CONFIG_SCALE_HX711_SCK_GPIO;
    scale_cfg.nvs_namespace = smartscale::ScaleSensor::kDefaultNvsNamespace;
    if (g_ctx.scale.init(scale_cfg)) {
        g_ctx.scale.run_startup_auto_tare();
    } else {
        ESP_LOGE(kTag, "Scale sensor failed to initialize");
    }

    // 3. Initialize DVP camera (PSRAM RGB565 QVGA) and esp-dl face embedder.
    if (!g_ctx.embedder.init(smartscale::active_camera_pinout())) {
        ESP_LOGE(kTag, "Face embedder failed to initialize");
    }

    // 4. Wire the 6-state EdgeFsm with hardware callbacks.
    smartscale::FsmConfig fsm_cfg;
    fsm_cfg.max_retries = CONFIG_SCALE_MAX_RETRIES;
    fsm_cfg.ack_timeout_ms = CONFIG_SCALE_ACK_TIMEOUT_MS;

    smartscale::FsmCallbacks cbs;
    cbs.embedder = []() -> smartscale::EmbeddingCapture {
        const auto res = g_ctx.embedder.capture_and_extract();
        smartscale::EmbeddingCapture cap;
        cap.ok = res.ok;
        cap.face_detected = res.face_detected;
        cap.confidence = res.confidence;
        cap.error_reason = res.error_reason;
        if (res.ok) {
            cap.embedding.assign(res.embedding.begin(), res.embedding.end());
        }
        return cap;
    };
    cbs.publish_unprofiled = [](const smartscale::UnprofiledPayload& payload) -> bool {
        return g_ctx.net.publish_unprofiled(payload);
    };
    cbs.wait_ack = [](const std::string& corr_id, uint32_t timeout_ms) -> smartscale::AckResult {
        return g_ctx.net.wait_for_ack(corr_id, timeout_ms);
    };
    cbs.feedback = [](smartscale::FeedbackEvent ev) {
        handle_feedback_event(ev);
    };
    cbs.sleep_ms = [](uint32_t ms) {
        vTaskDelay(pdMS_TO_TICKS(ms));
    };
    cbs.generate_correlation_id = []() -> std::string {
        return generate_uuid_v4();
    };
    cbs.current_utc_iso8601 = []() -> std::string {
        return g_ctx.net.format_utc_iso8601();
    };
    cbs.on_state_change = [](smartscale::FsmState st) {
        ESP_LOGI(kTag, "FSM -> %s", smartscale::fsm_state_name(st));
    };

    static smartscale::EdgeFsm fsm_instance(fsm_cfg, std::move(cbs));
    g_ctx.fsm = &fsm_instance;

    // 5. Launch FreeRTOS weigh-in and serial console tasks.
    xTaskCreatePinnedToCore(weigh_in_task, "weigh_in_task", 12288, nullptr, 5, nullptr, 1);
    xTaskCreatePinnedToCore(serial_console_task, "serial_console", 4096, nullptr, 2, nullptr, 0);
}
