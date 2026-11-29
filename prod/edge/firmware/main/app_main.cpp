#include <array>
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
#include "freertos/queue.h"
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

struct PendingEnrollRequest {
    char profile_id[64];
    int sample_count;
};

struct AppContext {
    smartscale::ScaleSensor scale;
    smartscale::FaceEmbedder embedder;
    smartscale::NetMqttClient net;
    smartscale::EdgeFsm* fsm = nullptr;
    QueueHandle_t enroll_queue = nullptr;
    volatile bool calibration_busy = false;
};

AppContext g_ctx;

std::string generate_uuid_v4() {
    uint8_t bytes[16] = {};
    esp_fill_random(bytes, sizeof(bytes));
    bytes[6] = static_cast<uint8_t>((bytes[6] & 0x0FU) | 0x40U);  // Version 4
    bytes[8] = static_cast<uint8_t>((bytes[8] & 0x3FU) | 0x80U);  // Variant RFC 4122

    char buf[37] = {};
    std::snprintf(
        buf, sizeof(buf),
        "%02x%02x%02x%02x-%02x%02x-%02x%02x-%02x%02x-%02x%02x%02x%02x%02x%02x",
        bytes[0], bytes[1], bytes[2], bytes[3],
        bytes[4], bytes[5],
        bytes[6], bytes[7],
        bytes[8], bytes[9],
        bytes[10], bytes[11], bytes[12], bytes[13], bytes[14], bytes[15]);
    return std::string(buf);
}

void init_feedback_gpios() {
#if CONFIG_SCALE_STATUS_LED_GPIO >= 0
    gpio_reset_pin(static_cast<gpio_num_t>(CONFIG_SCALE_STATUS_LED_GPIO));
    gpio_set_direction(static_cast<gpio_num_t>(CONFIG_SCALE_STATUS_LED_GPIO), GPIO_MODE_OUTPUT);
    gpio_set_level(static_cast<gpio_num_t>(CONFIG_SCALE_STATUS_LED_GPIO), 0);
#endif

#if CONFIG_SCALE_BUZZER_GPIO >= 0
    gpio_reset_pin(static_cast<gpio_num_t>(CONFIG_SCALE_BUZZER_GPIO));
    gpio_set_direction(static_cast<gpio_num_t>(CONFIG_SCALE_BUZZER_GPIO), GPIO_MODE_OUTPUT);
    gpio_set_level(static_cast<gpio_num_t>(CONFIG_SCALE_BUZZER_GPIO), 0);
#endif

#if CONFIG_SCALE_ENROLL_BUTTON_GPIO >= 0
    gpio_reset_pin(static_cast<gpio_num_t>(CONFIG_SCALE_ENROLL_BUTTON_GPIO));
    gpio_set_direction(static_cast<gpio_num_t>(CONFIG_SCALE_ENROLL_BUTTON_GPIO), GPIO_MODE_INPUT);
    gpio_set_pull_mode(static_cast<gpio_num_t>(CONFIG_SCALE_ENROLL_BUTTON_GPIO), GPIO_PULLUP_ONLY);
#endif
}

void pulse_feedback(int pulses, uint32_t on_ms, uint32_t off_ms) {
    for (int i = 0; i < pulses; ++i) {
#if CONFIG_SCALE_STATUS_LED_GPIO >= 0
        gpio_set_level(static_cast<gpio_num_t>(CONFIG_SCALE_STATUS_LED_GPIO), 1);
#endif
#if CONFIG_SCALE_BUZZER_GPIO >= 0
        gpio_set_level(static_cast<gpio_num_t>(CONFIG_SCALE_BUZZER_GPIO), 1);
#endif
        vTaskDelay(pdMS_TO_TICKS(on_ms));
#if CONFIG_SCALE_STATUS_LED_GPIO >= 0
        gpio_set_level(static_cast<gpio_num_t>(CONFIG_SCALE_STATUS_LED_GPIO), 0);
#endif
#if CONFIG_SCALE_BUZZER_GPIO >= 0
        gpio_set_level(static_cast<gpio_num_t>(CONFIG_SCALE_BUZZER_GPIO), 0);
#endif
        if (i + 1 < pulses) {
            vTaskDelay(pdMS_TO_TICKS(off_ms));
        }
    }
}

void handle_feedback_event(smartscale::FeedbackEvent ev) {
    switch (ev) {
        case smartscale::FeedbackEvent::kWeighingStarted:
#if CONFIG_SCALE_STATUS_LED_GPIO >= 0
            gpio_set_level(static_cast<gpio_num_t>(CONFIG_SCALE_STATUS_LED_GPIO), 1);
#endif
            break;
        case smartscale::FeedbackEvent::kWeightStabilized:
            pulse_feedback(1, 80, 50);
            break;
        case smartscale::FeedbackEvent::kMatchSuccess:
            pulse_feedback(2, 90, 80);
            break;
        case smartscale::FeedbackEvent::kRetryPrompt:
            pulse_feedback(1, 40, 40);
            break;
        case smartscale::FeedbackEvent::kMatchFailed:
            pulse_feedback(3, 180, 100);
            break;
        case smartscale::FeedbackEvent::kEnrollSampleCaptured:
            pulse_feedback(1, 60, 40);
            break;
        case smartscale::FeedbackEvent::kEnrollComplete:
            pulse_feedback(2, 120, 80);
            break;
        case smartscale::FeedbackEvent::kEnrollFailed:
            pulse_feedback(3, 200, 100);
            break;
    }
}

void init_nvs() {
    esp_err_t ret = nvs_flash_init();
    if (ret == ESP_ERR_NVS_NO_FREE_PAGES || ret == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        ESP_ERROR_CHECK(nvs_flash_erase());
        ret = nvs_flash_init();
    }
    ESP_ERROR_CHECK(ret);
}

void print_status() {
    const auto& cal = g_ctx.scale.calibration();
    const std::size_t free_heap = esp_get_free_heap_size();
    const std::size_t free_psram = heap_caps_get_free_size(MALLOC_CAP_SPIRAM);
    std::printf(
        "\n--- Smart Scale Status ---\n"
        "Device ID    : %s\n"
        "Cluster ID   : %s\n"
        "FSM State    : %s\n"
        "Wi-Fi        : %s\n"
        "SNTP Synced  : %s (%s)\n"
        "MQTT v5      : %s\n"
        "Calibration  : calibrated=%s tare=%ld scale_factor=%.4f\n"
        "Memory       : free_heap=%u bytes, free_psram=%u bytes\n"
        "--------------------------\n",
        g_ctx.net.config().device_id.c_str(),
        g_ctx.net.config().cluster_id.c_str(),
        g_ctx.fsm ? smartscale::fsm_state_name(g_ctx.fsm->state()) : "UNINIT",
        g_ctx.net.is_wifi_connected() ? "connected" : "disconnected",
        g_ctx.net.is_time_synced() ? "yes" : "no",
        g_ctx.net.format_utc_iso8601().c_str(),
        g_ctx.net.is_mqtt_connected() ? "connected" : "disconnected",
        g_ctx.scale.is_calibrated() ? "yes" : "no",
        static_cast<long>(cal.tare_offset),
        cal.scale_factor,
        static_cast<unsigned>(free_heap),
        static_cast<unsigned>(free_psram));
}

void enqueue_enrollment(const std::string& profile_id, int sample_count) {
    if (g_ctx.enroll_queue == nullptr || profile_id.empty()) {
        return;
    }
    PendingEnrollRequest req = {};
    std::strncpy(req.profile_id, profile_id.c_str(), sizeof(req.profile_id) - 1);
    req.sample_count = (sample_count >= 1 && sample_count <= 10) ? sample_count : 3;
    xQueueSend(g_ctx.enroll_queue, &req, 0);
}

void weigh_in_task(void* /*arg*/) {
    ESP_LOGI(kTag, "Weigh-in sampling loop started at 10 Hz");

    while (true) {
        if (g_ctx.calibration_busy) {
            vTaskDelay(pdMS_TO_TICKS(100));
            continue;
        }

        // Check for MQTT or console-requested direct enrollment mode.
        PendingEnrollRequest enroll_req = {};
        if (g_ctx.enroll_queue != nullptr &&
            xQueueReceive(g_ctx.enroll_queue, &enroll_req, 0) == pdTRUE) {
            ESP_LOGI(kTag, "Starting on-device enrollment for profile='%s' (%d samples)",
                     enroll_req.profile_id, enroll_req.sample_count);
            const auto res = g_ctx.fsm->run_enrollment_session(
                enroll_req.profile_id, enroll_req.sample_count);
            ESP_LOGI(kTag, "Enrollment finished: ok=%s samples=%d reason=%s",
                     res.ok ? "true" : "false", res.samples_published, res.error_reason.c_str());
            continue;
        }

        double weight_kg = 0.0;
        if (!g_ctx.scale.read_filtered_kg(weight_kg)) {
            continue;
        }

        auto outcome = g_ctx.fsm->on_weight_sample(weight_kg);
        if (outcome.has_value()) {
            if (outcome->matched) {
                ESP_LOGI(kTag, "Weigh-in matched: profile='%s' weight=%.2f kg dist=%.4f attempts=%d",
                         outcome->profile_name.c_str(), outcome->weight_kg,
                         outcome->cosine_distance, outcome->attempts_used);
            } else {
                ESP_LOGW(kTag, "Weigh-in failed: weight=%.2f kg reason=%s attempts=%d",
                         outcome->weight_kg, outcome->failure_reason.c_str(), outcome->attempts_used);
            }
            ESP_LOGI(kTag, "Post-session memory: free_heap=%u free_psram=%u",
                     static_cast<unsigned>(esp_get_free_heap_size()),
                     static_cast<unsigned>(heap_caps_get_free_size(MALLOC_CAP_SPIRAM)));
        }

        vTaskDelay(pdMS_TO_TICKS(100));
    }
}

void serial_console_task(void* /*arg*/) {
    std::printf("\nSmart Scale Serial Console ready. Type 'help' for commands.\n");
    std::string line;
    line.reserve(128);

    while (true) {
        const int ch = std::fgetc(stdin);
        if (ch == EOF) {
            vTaskDelay(pdMS_TO_TICKS(50));
            continue;
        }
        if (ch == '\r' || ch == '\n') {
            if (line.empty()) {
                continue;
            }

            if (line == "help") {
                std::printf(
                    "Commands:\n"
                    "  tare                     - Capture zero-load offset (30 samples) and save to NVS\n"
                    "  cal <ref_kg>             - Capture span calibration with known mass in kg\n"
                    "  enroll <profile_id> [n]  - Capture n embeddings (default 3) for direct enrollment\n"
                    "  status                   - Print network, calibration, FSM, and heap diagnostics\n");
            } else if (line == "status") {
                print_status();
            } else if (line == "tare") {
                g_ctx.calibration_busy = true;
                const bool ok = g_ctx.scale.calibrate_zero();
                g_ctx.calibration_busy = false;
                std::printf("Zero tare calibration %s (tare_offset=%ld)\n",
                            ok ? "SUCCEEDED" : "FAILED",
                            static_cast<long>(g_ctx.scale.calibration().tare_offset));
            } else if (line.rfind("cal ", 0) == 0) {
                const double ref_kg = std::strtod(line.c_str() + 4, nullptr);
                if (ref_kg <= 0.0) {
                    std::printf("Usage: cal <positive_weight_kg>\n");
                } else {
                    g_ctx.calibration_busy = true;
                    const bool ok = g_ctx.scale.calibrate_span(ref_kg);
                    g_ctx.calibration_busy = false;
                    std::printf("Span calibration (%.2f kg) %s (scale_factor=%.4f)\n",
                                ref_kg, ok ? "SUCCEEDED" : "FAILED",
                                g_ctx.scale.calibration().scale_factor);
                }
            } else if (line.rfind("enroll", 0) == 0) {
                char pid[64] = {};
                int count = 3;
                const int parsed = std::sscanf(line.c_str(), "enroll %63s %d", pid, &count);
                if (parsed >= 1) {
                    enqueue_enrollment(pid, count);
                    std::printf("Queued on-device enrollment for profile '%s' (%d samples)\n", pid, count);
                } else {
                    std::printf("Usage: enroll <profile_id> [sample_count]\n");
                }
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
    ESP_LOGI(kTag, "Booting Smart Scale ESP32-S3 Unified Firmware v%s", kFirmwareVersion);

    init_nvs();
    init_feedback_gpios();

    g_ctx.enroll_queue = xQueueCreate(2, sizeof(PendingEnrollRequest));

    // 1. Initialize networking, SNTP, and MQTT v5.
    smartscale::NetMqttConfig net_cfg;
    net_cfg.wifi_ssid = CONFIG_SCALE_WIFI_SSID;
    net_cfg.wifi_password = CONFIG_SCALE_WIFI_PASSWORD;
    net_cfg.mqtt_broker_uri = CONFIG_SCALE_MQTT_BROKER_URI;
    net_cfg.mqtt_username = CONFIG_SCALE_MQTT_USERNAME;
    net_cfg.mqtt_password = CONFIG_SCALE_MQTT_PASSWORD;
    net_cfg.device_id = CONFIG_SCALE_DEVICE_ID;
    net_cfg.cluster_id = CONFIG_SCALE_CLUSTER_ID;
#if defined(CONFIG_SCALE_PROTOCOL_IOMT_V1)
    net_cfg.protocol_mode = smartscale::ProtocolMode::kIomtV1;
#else
    net_cfg.protocol_mode = smartscale::ProtocolMode::kSmartScaleV1;
#endif
    net_cfg.sntp_server = CONFIG_SCALE_SNTP_SERVER;
    net_cfg.firmware_version = kFirmwareVersion;

    g_ctx.net.set_enroll_callback([](const smartscale::EnrollStartCommand& cmd) {
        enqueue_enrollment(cmd.profile_id, cmd.sample_count);
    });
    g_ctx.net.start(net_cfg);

    // 2. Initialize HX711 scale sensor and run startup auto-tare if stable.
    smartscale::ScaleSensorConfig scale_cfg;
    scale_cfg.dout_gpio = CONFIG_SCALE_HX711_DOUT_GPIO;
    scale_cfg.sck_gpio = CONFIG_SCALE_HX711_SCK_GPIO;
    scale_cfg.nvs_namespace = smartscale::ScaleSensor::kDefaultNvsNamespace;
    if (g_ctx.scale.init(scale_cfg)) {
        g_ctx.scale.run_startup_auto_tare();
    } else {
        ESP_LOGE(kTag, "Scale sensor failed to initialize");
    }

    // 3. Initialize camera (PSRAM RGB565 QVGA) and esp-dl face embedder.
    if (!g_ctx.embedder.init(smartscale::active_camera_pinout())) {
        ESP_LOGE(kTag, "Face embedder failed to initialize");
    }

    // 4. Wire the 6-state EdgeFsm with hardware callbacks.
    smartscale::FsmConfig fsm_cfg;
    fsm_cfg.device_id = g_ctx.net.config().device_id;
    fsm_cfg.cluster_id = g_ctx.net.config().cluster_id;
    fsm_cfg.max_retries = CONFIG_SCALE_MAX_RETRIES;
    fsm_cfg.ack_timeout_ms = CONFIG_SCALE_ACK_TIMEOUT_MS;

    smartscale::FsmCallbacks cbs;
    cbs.embedder = []() -> smartscale::EmbeddingCapture {
        const auto res = g_ctx.embedder.capture_and_extract();
        smartscale::EmbeddingCapture cap;
        cap.ok = res.ok;
        cap.face_detected = res.face_detected;
        cap.model_version = res.model_version;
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
    cbs.publish_enroll = [](const smartscale::EnrollSamplePayload& sample) -> bool {
        return g_ctx.net.publish_enroll_sample(sample);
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
