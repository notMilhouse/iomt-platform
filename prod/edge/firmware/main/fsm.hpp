#pragma once

#include <cstdint>
#include <functional>
#include <optional>
#include <string>
#include <vector>

#include "protocol_codec.hpp"
#include "scale_filter.hpp"

namespace smartscale {

/// Six-state edge weigh-in FSM plus on-device biometric enrollment state.
enum class FsmState {
    kIdle,
    kMeasuring,
    kStabilized,
    kCapturingFace,
    kExtractingEmbedding,
    kAwaitingAck,
    kEnrolling
};

/// Local hardware feedback events mapped to status LED and piezo buzzer patterns.
enum class FeedbackEvent {
    kWeighingStarted,
    kWeightStabilized,
    kMatchSuccess,
    kRetryPrompt,
    kMatchFailed,
    kEnrollSampleCaptured,
    kEnrollComplete,
    kEnrollFailed
};

/// Result returned by the injected face capture & embedding extraction callback.
struct EmbeddingCapture {
    bool ok = false;
    bool face_detected = false;
    std::vector<float> embedding;
    std::string model_version = "espdl:mfn_s8:v1";
    float confidence = 0.0f;
    std::string error_reason;
};

/// Summary outcome of a single weigh-in session.
struct WeighInOutcome {
    bool matched = false;
    int attempts_used = 0;
    std::string correlation_id;
    double weight_kg = 0.0;
    std::string profile_id;
    std::string profile_name;
    double cosine_distance = 0.0;
    std::string failure_reason;
};

/// Summary outcome of a direct on-device biometric enrollment session.
struct EnrollOutcome {
    bool ok = false;
    int samples_published = 0;
    std::string profile_id;
    std::string error_reason;
};

struct FsmConfig {
    std::string device_id = "esp32s3-scale-01";
    std::string cluster_id = "home-main";
    int max_retries = 3;
    uint32_t ack_timeout_ms = 10000;
    uint32_t retry_delay_ms = 1000;
    uint32_t enroll_sample_delay_ms = 600;
    WeightStabilityDetector::Config stability_cfg{};
};

struct FsmCallbacks {
    using EmbedderFn = std::function<EmbeddingCapture()>;
    using PublishFn = std::function<bool(const UnprofiledPayload&)>;
    using WaitAckFn = std::function<AckResult(const std::string& correlation_id, uint32_t timeout_ms)>;
    using PublishEnrollFn = std::function<bool(const EnrollSamplePayload&)>;
    using FeedbackFn = std::function<void(FeedbackEvent)>;
    using SleepFn = std::function<void(uint32_t ms)>;
    using CorrelationIdFn = std::function<std::string()>;
    using TimestampFn = std::function<std::string()>;
    using StateObserverFn = std::function<void(FsmState)>;

    EmbedderFn embedder;
    PublishFn publish_unprofiled;
    WaitAckFn wait_ack;
    PublishEnrollFn publish_enroll;
    FeedbackFn feedback;
    SleepFn sleep_ms;
    CorrelationIdFn generate_correlation_id;
    TimestampFn current_utc_iso8601;
    StateObserverFn on_state_change;
};

/// Hardware-agnostic 6-state edge weigh-in FSM with retry orchestration and enrollment mode.
class EdgeFsm {
public:
    EdgeFsm(const FsmConfig& cfg, FsmCallbacks callbacks) noexcept;

    /// Feeds one filtered weight sample (kg) at 10 Hz into the stability detector.
    /// When the scale stabilizes, executes the full capture -> embed -> publish -> ack loop
    /// and returns the WeighInOutcome; otherwise returns std::nullopt.
    std::optional<WeighInOutcome> on_weight_sample(double filtered_weight_kg) noexcept;

    /// Executes the biometric capture, MQTT publish, and retry flow for an already-stabilized weight.
    WeighInOutcome run_weigh_in_session(double stabilized_weight_kg) noexcept;

    /// Captures and publishes target_samples embeddings directly from the edge device
    /// for profile_id to guarantee exact hardware-quantization parity.
    EnrollOutcome run_enrollment_session(const std::string& profile_id, int target_samples = 3) noexcept;

    void reset() noexcept;

    FsmState state() const noexcept { return state_; }
    const WeightStabilityDetector& stability_detector() const noexcept { return detector_; }

private:
    void set_state(FsmState next) noexcept;
    void emit_feedback(FeedbackEvent event) noexcept;
    void sleep_ms(uint32_t ms) noexcept;

    FsmConfig cfg_;
    FsmCallbacks cb_;
    WeightStabilityDetector detector_;
    FsmState state_ = FsmState::kIdle;
};

const char* fsm_state_name(FsmState state) noexcept;

}  // namespace smartscale
