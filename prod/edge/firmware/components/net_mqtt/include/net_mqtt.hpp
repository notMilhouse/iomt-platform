#pragma once

#include <cstdint>
#include <functional>
#include <string>

#include "protocol_codec.hpp"

namespace smartscale {

struct NetMqttConfig {
    std::string wifi_ssid;
    std::string wifi_password;
    std::string mqtt_broker_uri;
    std::string mqtt_username;
    std::string mqtt_password;
    std::string device_id = "esp32s3-scale-01";
    std::string cluster_id = "home-main";
    ProtocolMode protocol_mode = ProtocolMode::kSmartScaleV1;
    std::string sntp_server = "pool.ntp.org";
    std::string firmware_version = "1.0.0";
    const char* ca_cert_pem = nullptr;  // Optional PEM CA certificate for mqtts://
};

using EnrollStartCallback = std::function<void(const EnrollStartCommand&)>;

/// Manages Wi-Fi station connectivity (exponential backoff 1s -> 30s), SNTP UTC clock sync,
/// and MQTT v5 messaging with LWT, birth presence, and correlation-matched acknowledgements.
class NetMqttClient {
public:
    static constexpr uint32_t kReconnectInitialMs = 1000;
    static constexpr uint32_t kReconnectMaxMs = 30000;
    static constexpr const char* kNvsConfigNamespace = "net_cfg";

    NetMqttClient() noexcept = default;
    ~NetMqttClient() noexcept;

    NetMqttClient(const NetMqttClient&) = delete;
    NetMqttClient& operator=(const NetMqttClient&) = delete;

    /// Loads optional NVS credential overrides ("net_cfg") and starts Wi-Fi + SNTP + MQTT v5.
    bool start(const NetMqttConfig& cfg) noexcept;

    /// Publishes an unprofiled weigh-in payload at QoS 1.
    bool publish_unprofiled(const UnprofiledPayload& payload) noexcept;

    /// Publishes a direct on-device enrollment sample at QoS 1.
    bool publish_enroll_sample(const EnrollSamplePayload& payload) noexcept;

    /// Publishes retained online/offline presence payload at QoS 1.
    bool publish_status(const std::string& status) noexcept;

    /// Blocks until a matching profiled/failed ack arrives for correlation_id or timeout_ms elapses.
    AckResult wait_for_ack(const std::string& correlation_id, uint32_t timeout_ms) noexcept;

    /// Registers a callback invoked when an enroll/start MQTT command arrives.
    void set_enroll_callback(EnrollStartCallback cb) noexcept;

    /// Formats the current system UTC time as ISO-8601 ("YYYY-MM-DDTHH:MM:SSZ").
    std::string format_utc_iso8601() const noexcept;

    bool is_wifi_connected() const noexcept { return wifi_connected_; }
    bool is_time_synced() const noexcept;
    bool is_mqtt_connected() const noexcept { return mqtt_connected_; }
    const NetMqttConfig& config() const noexcept { return cfg_; }

private:
    void load_nvs_overrides() noexcept;
    void start_sntp() noexcept;
    void start_mqtt() noexcept;
    void handle_mqtt_data(const std::string& topic, const std::string& data) noexcept;

#ifdef ESP_PLATFORM
    static void wifi_event_handler(void* arg, const char* base, int32_t id, void* data);
    static void mqtt_event_handler(void* arg, const char* base, int32_t id, void* data);
#endif

    NetMqttConfig cfg_{};
    EnrollStartCallback enroll_cb_;
    bool wifi_connected_ = false;
    bool mqtt_connected_ = false;
    bool sntp_started_ = false;
    uint32_t reconnect_delay_ms_ = kReconnectInitialMs;

    std::string lwt_topic_;
    std::string lwt_payload_;

    std::string pending_correlation_id_;
    AckResult pending_ack_{};
    bool has_pending_ack_ = false;

    void* mqtt_client_ = nullptr;
    void* ack_mutex_ = nullptr;
    void* ack_sem_ = nullptr;
    void* reconnect_timer_ = nullptr;
};

}  // namespace smartscale
