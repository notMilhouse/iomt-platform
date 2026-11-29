#pragma once

#include <cstdint>
#include <optional>
#include <string>
#include <vector>

namespace smartscale {

/// Supported MQTT topic & payload contracts.
enum class ProtocolMode {
    kSmartScaleV1,
    kIomtV1
};

/// Outbound weigh-in payload submitted to HubService for biometric matching.
struct UnprofiledPayload {
    std::string correlation_id;
    std::string device_id;
    std::string cluster_id;
    int attempt = 1;
    double weight_kg = 0.0;
    std::string measured_at_iso;
    std::string model_version = "espdl:mfn_s8:v1";
    std::vector<float> embedding;
};

/// Outbound device presence message (birth and LWT).
struct StatusPayload {
    std::string device_id;
    std::string cluster_id;
    std::string device_type = "esp32s3";
    std::string status = "online";
    std::string firmware_version = "1.0.0";
    std::string timestamp_iso;
};

/// Outbound on-device enrollment sample payload.
struct EnrollSamplePayload {
    std::string profile_id;
    std::string device_id;
    std::string cluster_id;
    int sample_index = 1;
    int total_samples = 3;
    std::string model_version = "espdl:mfn_s8:v1";
    std::vector<float> embedding;
    std::string timestamp_iso;
};

/// Inbound acknowledgement indicating a profile match was recorded.
struct ProfiledAck {
    std::string correlation_id;
    std::string profile_id;
    std::string profile_name;
    double weight_kg = 0.0;
    double cosine_distance = 0.0;
};

/// Inbound acknowledgement indicating identification or validation failed.
struct FailedAck {
    std::string correlation_id;
    std::string reason;
    std::string message;
    std::optional<double> best_distance;
    bool retry_allowed = false;
};

/// Inbound command requesting direct on-device biometric enrollment.
struct EnrollStartCommand {
    std::string profile_id;
    int sample_count = 3;
};

enum class AckStatus {
    kProfiled,
    kFailed,
    kTimeout
};

struct AckResult {
    AckStatus status = AckStatus::kTimeout;
    ProfiledAck profiled;
    FailedAck failed;
};

// Topic builders
std::string topic_unprofiled(ProtocolMode mode, const std::string& device_id, const std::string& cluster_id = "");
std::string topic_profiled(ProtocolMode mode, const std::string& device_id, const std::string& cluster_id = "");
std::string topic_failed(ProtocolMode mode, const std::string& device_id, const std::string& cluster_id = "");
std::string topic_status(ProtocolMode mode, const std::string& device_id, const std::string& cluster_id = "");
std::string topic_enroll_start(ProtocolMode mode, const std::string& device_id, const std::string& cluster_id = "");
std::string topic_enroll_sample(ProtocolMode mode, const std::string& device_id, const std::string& cluster_id = "");

// JSON serializers
std::string serialize_unprofiled(ProtocolMode mode, const UnprofiledPayload& payload);
std::string serialize_status(ProtocolMode mode, const StatusPayload& payload);
std::string serialize_enroll_sample(ProtocolMode mode, const EnrollSamplePayload& payload);

// JSON parsers (compatible with both smartscale/v1 and iomt/v1 ack schemas)
bool parse_profiled_ack(const std::string& json, ProfiledAck& out) noexcept;
bool parse_failed_ack(const std::string& json, FailedAck& out) noexcept;
bool parse_enroll_start(const std::string& json, EnrollStartCommand& out) noexcept;

}  // namespace smartscale
