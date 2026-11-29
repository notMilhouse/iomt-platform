#include "net_mqtt.hpp"

#include <ctime>

#ifdef ESP_PLATFORM

#include <algorithm>
#include <cstring>

#include "esp_event.h"
#include "esp_log.h"
#include "esp_netif.h"
#include "esp_sntp.h"
#include "esp_timer.h"
#include "esp_wifi.h"
#include "freertos/FreeRTOS.h"
#include "freertos/semphr.h"
#include "freertos/task.h"
#include "mqtt_client.h"
#include "nvs.h"

namespace smartscale {

namespace {

constexpr const char* kTag = "net_mqtt";
constexpr time_t kMinValidEpoch = 1700000000;  // 2023-11-14 UTC sanity floor

bool read_nvs_string(nvs_handle_t handle, const char* key, std::string& out) noexcept {
    std::size_t required = 0;
    if (nvs_get_str(handle, key, nullptr, &required) != ESP_OK || required <= 1) {
        return false;
    }
    std::string buf(required, '\0');
    if (nvs_get_str(handle, key, buf.data(), &required) != ESP_OK) {
        return false;
    }
    if (!buf.empty() && buf.back() == '\0') {
        buf.pop_back();
    }
    out = std::move(buf);
    return true;
}

void wifi_reconnect_timer_cb(void* /*arg*/) {
    ESP_LOGI(kTag, "Attempting Wi-Fi reconnection...");
    esp_wifi_connect();
}

}  // namespace

NetMqttClient::~NetMqttClient() noexcept {
    if (reconnect_timer_ != nullptr) {
        auto* timer = static_cast<esp_timer_handle_t>(reconnect_timer_);
        esp_timer_stop(timer);
        esp_timer_delete(timer);
        reconnect_timer_ = nullptr;
    }
    if (mqtt_client_ != nullptr) {
        esp_mqtt_client_stop(static_cast<esp_mqtt_client_handle_t>(mqtt_client_));
        esp_mqtt_client_destroy(static_cast<esp_mqtt_client_handle_t>(mqtt_client_));
        mqtt_client_ = nullptr;
    }
    if (ack_sem_ != nullptr) {
        vSemaphoreDelete(static_cast<SemaphoreHandle_t>(ack_sem_));
        ack_sem_ = nullptr;
    }
    if (ack_mutex_ != nullptr) {
        vSemaphoreDelete(static_cast<SemaphoreHandle_t>(ack_mutex_));
        ack_mutex_ = nullptr;
    }
}

void NetMqttClient::load_nvs_overrides() noexcept {
    nvs_handle_t handle = 0;
    if (nvs_open(kNvsConfigNamespace, NVS_READONLY, &handle) != ESP_OK) {
        return;
    }
    read_nvs_string(handle, "wifi_ssid", cfg_.wifi_ssid);
    read_nvs_string(handle, "wifi_pass", cfg_.wifi_password);
    read_nvs_string(handle, "mqtt_uri", cfg_.mqtt_broker_uri);
    read_nvs_string(handle, "mqtt_user", cfg_.mqtt_username);
    read_nvs_string(handle, "mqtt_pass", cfg_.mqtt_password);
    read_nvs_string(handle, "device_id", cfg_.device_id);
    read_nvs_string(handle, "cluster_id", cfg_.cluster_id);
    nvs_close(handle);
}

bool NetMqttClient::start(const NetMqttConfig& cfg) noexcept {
    cfg_ = cfg;
    load_nvs_overrides();

    ack_mutex_ = xSemaphoreCreateMutex();
    ack_sem_ = xSemaphoreCreateBinary();
    if (ack_mutex_ == nullptr || ack_sem_ == nullptr) {
        ESP_LOGE(kTag, "Failed to create synchronization primitives");
        return false;
    }

    esp_timer_create_args_t timer_args = {};
    timer_args.callback = &wifi_reconnect_timer_cb;
    timer_args.arg = this;
    timer_args.name = "wifi_backoff";
    esp_timer_handle_t timer = nullptr;
    if (esp_timer_create(&timer_args, &timer) == ESP_OK) {
        reconnect_timer_ = timer;
    }

    ESP_ERROR_CHECK(esp_netif_init());
    esp_err_t loop_err = esp_event_loop_create_default();
    if (loop_err != ESP_OK && loop_err != ESP_ERR_INVALID_STATE) {
        ESP_LOGE(kTag, "esp_event_loop_create_default failed: %s", esp_err_to_name(loop_err));
        return false;
    }
    esp_netif_create_default_wifi_sta();

    wifi_init_config_t wifi_init_cfg = WIFI_INIT_CONFIG_DEFAULT();
    ESP_ERROR_CHECK(esp_wifi_init(&wifi_init_cfg));

    ESP_ERROR_CHECK(esp_event_handler_instance_register(
        WIFI_EVENT, ESP_EVENT_ANY_ID,
        reinterpret_cast<esp_event_handler_t>(&NetMqttClient::wifi_event_handler),
        this, nullptr));
    ESP_ERROR_CHECK(esp_event_handler_instance_register(
        IP_EVENT, IP_EVENT_STA_GOT_IP,
        reinterpret_cast<esp_event_handler_t>(&NetMqttClient::wifi_event_handler),
        this, nullptr));

    wifi_config_t wifi_cfg = {};
    std::strncpy(reinterpret_cast<char*>(wifi_cfg.sta.ssid),
                 cfg_.wifi_ssid.c_str(), sizeof(wifi_cfg.sta.ssid) - 1);
    std::strncpy(reinterpret_cast<char*>(wifi_cfg.sta.password),
                 cfg_.wifi_password.c_str(), sizeof(wifi_cfg.sta.password) - 1);
    wifi_cfg.sta.threshold.authmode =
        cfg_.wifi_password.empty() ? WIFI_AUTH_OPEN : WIFI_AUTH_WPA2_PSK;

    ESP_ERROR_CHECK(esp_wifi_set_mode(WIFI_MODE_STA));
    ESP_ERROR_CHECK(esp_wifi_set_config(WIFI_IF_STA, &wifi_cfg));
    ESP_ERROR_CHECK(esp_wifi_start());

    ESP_LOGI(kTag, "Wi-Fi station initialized for SSID '%s'", cfg_.wifi_ssid.c_str());
    return true;
}

void NetMqttClient::wifi_event_handler(void* arg, const char* base, int32_t id, void* /*data*/) {
    auto* self = static_cast<NetMqttClient*>(arg);
    if (self == nullptr) {
        return;
    }

    if (base == WIFI_EVENT && id == WIFI_EVENT_STA_START) {
        esp_wifi_connect();
    } else if (base == WIFI_EVENT && id == WIFI_EVENT_STA_DISCONNECTED) {
        self->wifi_connected_ = false;
        const uint32_t delay_ms = self->reconnect_delay_ms_;
        self->reconnect_delay_ms_ = std::min(delay_ms * 2U, kReconnectMaxMs);
        ESP_LOGW(kTag, "Wi-Fi disconnected; scheduling reconnect in %lu ms",
                 static_cast<unsigned long>(delay_ms));
        if (self->reconnect_timer_ != nullptr) {
            auto* timer = static_cast<esp_timer_handle_t>(self->reconnect_timer_);
            esp_timer_stop(timer);
            esp_timer_start_once(timer, static_cast<uint64_t>(delay_ms) * 1000ULL);
        }
    } else if (base == IP_EVENT && id == IP_EVENT_STA_GOT_IP) {
        self->wifi_connected_ = true;
        self->reconnect_delay_ms_ = kReconnectInitialMs;
        ESP_LOGI(kTag, "Wi-Fi IP acquired; initializing SNTP and MQTT v5");
        self->start_sntp();
        self->start_mqtt();
    }
}

void NetMqttClient::start_sntp() noexcept {
    if (sntp_started_) {
        return;
    }
    esp_sntp_setoperatingmode(ESP_SNTP_OPMODE_POLL);
    esp_sntp_setservername(0, cfg_.sntp_server.c_str());
    esp_sntp_init();
    sntp_started_ = true;
    ESP_LOGI(kTag, "SNTP UTC sync started (server=%s)", cfg_.sntp_server.c_str());
}

void NetMqttClient::start_mqtt() noexcept {
    if (mqtt_client_ != nullptr) {
        return;
    }

    lwt_topic_ = topic_status(cfg_.protocol_mode, cfg_.device_id, cfg_.cluster_id);
    StatusPayload lwt_status;
    lwt_status.device_id = cfg_.device_id;
    lwt_status.cluster_id = cfg_.cluster_id;
    lwt_status.device_type = "esp32s3";
    lwt_status.status = "offline";
    lwt_status.firmware_version = cfg_.firmware_version;
    lwt_payload_ = serialize_status(cfg_.protocol_mode, lwt_status);

    esp_mqtt_client_config_t mqtt_cfg = {};
    mqtt_cfg.broker.address.uri = cfg_.mqtt_broker_uri.c_str();
    if (cfg_.ca_cert_pem != nullptr) {
        mqtt_cfg.broker.verification.certificate = cfg_.ca_cert_pem;
    }
    mqtt_cfg.credentials.client_id = cfg_.device_id.c_str();
    if (!cfg_.mqtt_username.empty()) {
        mqtt_cfg.credentials.username = cfg_.mqtt_username.c_str();
    }
    if (!cfg_.mqtt_password.empty()) {
        mqtt_cfg.credentials.authentication.password = cfg_.mqtt_password.c_str();
    }
    mqtt_cfg.session.protocol_ver = MQTT_PROTOCOL_V_5;
    mqtt_cfg.session.keepalive = 60;
    mqtt_cfg.session.last_will.topic = lwt_topic_.c_str();
    mqtt_cfg.session.last_will.msg = lwt_payload_.c_str();
    mqtt_cfg.session.last_will.msg_len = static_cast<int>(lwt_payload_.size());
    mqtt_cfg.session.last_will.qos = 1;
    mqtt_cfg.session.last_will.retain = 1;
    mqtt_cfg.network.disable_auto_reconnect = false;
    mqtt_cfg.network.reconnect_timeout_ms = 5000;

    esp_mqtt_client_handle_t client = esp_mqtt_client_init(&mqtt_cfg);
    if (client == nullptr) {
        ESP_LOGE(kTag, "esp_mqtt_client_init failed");
        return;
    }

    esp_mqtt_client_register_event(
        client, MQTT_EVENT_ANY,
        reinterpret_cast<esp_event_handler_t>(&NetMqttClient::mqtt_event_handler),
        this);
    esp_mqtt_client_start(client);
    mqtt_client_ = client;
}

void NetMqttClient::mqtt_event_handler(void* arg, const char* /*base*/, int32_t id, void* data) {
    auto* self = static_cast<NetMqttClient*>(arg);
    auto* event = static_cast<esp_mqtt_event_handle_t>(data);
    if (self == nullptr || event == nullptr) {
        return;
    }

    switch (static_cast<esp_mqtt_event_id_t>(id)) {
        case MQTT_EVENT_CONNECTED: {
            self->mqtt_connected_ = true;
            ESP_LOGI(kTag, "MQTT v5 connected to %s", self->cfg_.mqtt_broker_uri.c_str());

            const std::string profiled_t = topic_profiled(
                self->cfg_.protocol_mode, self->cfg_.device_id, self->cfg_.cluster_id);
            const std::string failed_t = topic_failed(
                self->cfg_.protocol_mode, self->cfg_.device_id, self->cfg_.cluster_id);
            const std::string enroll_t = topic_enroll_start(
                self->cfg_.protocol_mode, self->cfg_.device_id, self->cfg_.cluster_id);

            auto* client = static_cast<esp_mqtt_client_handle_t>(self->mqtt_client_);
            esp_mqtt_client_subscribe(client, profiled_t.c_str(), 1);
            esp_mqtt_client_subscribe(client, failed_t.c_str(), 1);
            esp_mqtt_client_subscribe(client, enroll_t.c_str(), 1);

            self->publish_status("online");
            break;
        }
        case MQTT_EVENT_DISCONNECTED: {
            self->mqtt_connected_ = false;
            ESP_LOGW(kTag, "MQTT v5 disconnected (auto-reconnect active)");
            break;
        }
        case MQTT_EVENT_DATA: {
            if (event->topic != nullptr && event->data != nullptr &&
                event->topic_len > 0 && event->data_len > 0) {
                std::string topic(event->topic, static_cast<std::size_t>(event->topic_len));
                std::string payload(event->data, static_cast<std::size_t>(event->data_len));
                self->handle_mqtt_data(topic, payload);
            }
            break;
        }
        case MQTT_EVENT_ERROR: {
            ESP_LOGE(kTag, "MQTT transport error");
            break;
        }
        default:
            break;
    }
}

void NetMqttClient::handle_mqtt_data(const std::string& topic, const std::string& data) noexcept {
    const std::string profiled_t = topic_profiled(cfg_.protocol_mode, cfg_.device_id, cfg_.cluster_id);
    const std::string failed_t = topic_failed(cfg_.protocol_mode, cfg_.device_id, cfg_.cluster_id);
    const std::string enroll_t = topic_enroll_start(cfg_.protocol_mode, cfg_.device_id, cfg_.cluster_id);

    if (topic == enroll_t) {
        EnrollStartCommand cmd;
        if (parse_enroll_start(data, cmd) && enroll_cb_) {
            enroll_cb_(cmd);
        }
        return;
    }

    AckResult ack;
    std::string corr_id;
    if (topic == profiled_t) {
        if (!parse_profiled_ack(data, ack.profiled)) {
            ESP_LOGW(kTag, "Failed to parse profiled ack payload");
            return;
        }
        ack.status = AckStatus::kProfiled;
        corr_id = ack.profiled.correlation_id;
    } else if (topic == failed_t) {
        if (!parse_failed_ack(data, ack.failed)) {
            ESP_LOGW(kTag, "Failed to parse failed ack payload");
            return;
        }
        ack.status = AckStatus::kFailed;
        corr_id = ack.failed.correlation_id;
    } else {
        return;
    }

    auto* mtx = static_cast<SemaphoreHandle_t>(ack_mutex_);
    auto* sem = static_cast<SemaphoreHandle_t>(ack_sem_);
    if (xSemaphoreTake(mtx, pdMS_TO_TICKS(100)) == pdTRUE) {
        if (!pending_correlation_id_.empty() && pending_correlation_id_ == corr_id) {
            pending_ack_ = std::move(ack);
            has_pending_ack_ = true;
            xSemaphoreGive(sem);
        }
        xSemaphoreGive(mtx);
    }
}

bool NetMqttClient::publish_status(const std::string& status) noexcept {
    if (mqtt_client_ == nullptr) {
        return false;
    }
    StatusPayload payload;
    payload.device_id = cfg_.device_id;
    payload.cluster_id = cfg_.cluster_id;
    payload.device_type = "esp32s3";
    payload.status = status;
    payload.firmware_version = cfg_.firmware_version;
    payload.timestamp_iso = format_utc_iso8601();

    const std::string topic = topic_status(cfg_.protocol_mode, cfg_.device_id, cfg_.cluster_id);
    const std::string json = serialize_status(cfg_.protocol_mode, payload);
    const int msg_id = esp_mqtt_client_publish(
        static_cast<esp_mqtt_client_handle_t>(mqtt_client_),
        topic.c_str(), json.c_str(), static_cast<int>(json.size()), 1, 1);
    return msg_id >= 0;
}

bool NetMqttClient::publish_unprofiled(const UnprofiledPayload& payload) noexcept {
    if (mqtt_client_ == nullptr || !mqtt_connected_) {
        return false;
    }

    // Arm correlation matcher before publishing to prevent ack race conditions.
    auto* mtx = static_cast<SemaphoreHandle_t>(ack_mutex_);
    auto* sem = static_cast<SemaphoreHandle_t>(ack_sem_);
    if (xSemaphoreTake(mtx, pdMS_TO_TICKS(100)) == pdTRUE) {
        pending_correlation_id_ = payload.correlation_id;
        has_pending_ack_ = false;
        xSemaphoreTake(sem, 0);  // Drain any stale signal.
        xSemaphoreGive(mtx);
    }

    const std::string topic = topic_unprofiled(cfg_.protocol_mode, cfg_.device_id, cfg_.cluster_id);
    const std::string json = serialize_unprofiled(cfg_.protocol_mode, payload);
    const int msg_id = esp_mqtt_client_publish(
        static_cast<esp_mqtt_client_handle_t>(mqtt_client_),
        topic.c_str(), json.c_str(), static_cast<int>(json.size()), 1, 0);
    return msg_id >= 0;
}

bool NetMqttClient::publish_enroll_sample(const EnrollSamplePayload& payload) noexcept {
    if (mqtt_client_ == nullptr || !mqtt_connected_) {
        return false;
    }
    const std::string topic = topic_enroll_sample(cfg_.protocol_mode, cfg_.device_id, cfg_.cluster_id);
    const std::string json = serialize_enroll_sample(cfg_.protocol_mode, payload);
    const int msg_id = esp_mqtt_client_publish(
        static_cast<esp_mqtt_client_handle_t>(mqtt_client_),
        topic.c_str(), json.c_str(), static_cast<int>(json.size()), 1, 0);
    return msg_id >= 0;
}

AckResult NetMqttClient::wait_for_ack(const std::string& correlation_id, uint32_t timeout_ms) noexcept {
    AckResult result;
    result.status = AckStatus::kTimeout;

    auto* mtx = static_cast<SemaphoreHandle_t>(ack_mutex_);
    auto* sem = static_cast<SemaphoreHandle_t>(ack_sem_);

    if (xSemaphoreTake(sem, pdMS_TO_TICKS(timeout_ms)) == pdTRUE) {
        if (xSemaphoreTake(mtx, pdMS_TO_TICKS(100)) == pdTRUE) {
            if (has_pending_ack_ && pending_correlation_id_ == correlation_id) {
                result = pending_ack_;
            }
            pending_correlation_id_.clear();
            has_pending_ack_ = false;
            xSemaphoreGive(mtx);
        }
    } else if (xSemaphoreTake(mtx, pdMS_TO_TICKS(100)) == pdTRUE) {
        pending_correlation_id_.clear();
        has_pending_ack_ = false;
        xSemaphoreGive(mtx);
    }

    return result;
}

void NetMqttClient::set_enroll_callback(EnrollStartCallback cb) noexcept {
    enroll_cb_ = std::move(cb);
}

bool NetMqttClient::is_time_synced() const noexcept {
    return std::time(nullptr) >= kMinValidEpoch;
}

std::string NetMqttClient::format_utc_iso8601() const noexcept {
    const time_t now = std::time(nullptr);
    struct tm utc_tm = {};
    gmtime_r(&now, &utc_tm);
    char buf[32] = {};
    std::strftime(buf, sizeof(buf), "%Y-%m-%dT%H:%M:%SZ", &utc_tm);
    return std::string(buf);
}

}  // namespace smartscale

#endif  // ESP_PLATFORM
