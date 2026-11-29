#pragma once

#include <cstddef>
#include <optional>
#include <string>
#include <vector>

namespace smartscale {

/// Exact MQTT topic names for the smart scale edge-to-fog messaging contract.
inline constexpr const char* kTopicMeasurementTakenUnprofiled = "MeasurementTakenUnprofiled";
inline constexpr const char* kTopicMeasurementRegisteredProfiled = "MeasurementRegisteredProfiled";
inline constexpr const char* kTopicMeasurementFailedUnprofiled = "MeasurementFailedUnprofiled";

inline constexpr std::size_t kExpectedEmbeddingSize = 512;

/// Outbound payload published to `MeasurementTakenUnprofiled`.
struct UnprofiledPayload {
    std::string correlation_id;
    double weight_kg = 0.0;
    std::string measured_at_iso;
    std::vector<float> embedding;
};

/// Inbound acknowledgement received on `MeasurementRegisteredProfiled`.
struct ProfiledAck {
    std::string correlation_id;
    std::string profile_id;
    std::string profile_name;
    std::string measurement_id;
    double weight_kg = 0.0;
    double cosine_distance = 0.0;
};

/// Inbound failure notification received on `MeasurementFailedUnprofiled`.
struct FailedAck {
    std::string correlation_id;
    std::string reason;
    std::optional<double> best_distance;
    bool retry_allowed = false;
};

enum class AckStatus {
    kTimeout,
    kProfiled,
    kFailed
};

struct AckResult {
    AckStatus status = AckStatus::kTimeout;
    ProfiledAck profiled;
    FailedAck failed;
};

/// Serializes an unprofiled measurement payload to JSON:
/// { "correlationId", "weightKg", "measuredAt", "embedding" }
std::string serialize_unprofiled(const UnprofiledPayload& payload);

/// Parses a JSON acknowledgement from `MeasurementRegisteredProfiled`.
bool parse_profiled_ack(const std::string& json, ProfiledAck& out) noexcept;

/// Parses a JSON failure notification from `MeasurementFailedUnprofiled`.
bool parse_failed_ack(const std::string& json, FailedAck& out) noexcept;

}  // namespace smartscale
