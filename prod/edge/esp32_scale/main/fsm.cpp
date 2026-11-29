#include "fsm.hpp"

#include <utility>

namespace smartscale {

const char* fsm_state_name(FsmState state) noexcept {
    switch (state) {
        case FsmState::IdleState:
            return "IdleState";
        case FsmState::WeightMeasuringState:
            return "WeightMeasuringState";
        case FsmState::WeightStabilizedState:
            return "WeightStabilizedState";
        case FsmState::FaceDetectionState:
            return "FaceDetectionState";
        case FsmState::FaceFeatureExtractionState:
            return "FaceFeatureExtractionState";
        case FsmState::MeasurementCastState:
            return "MeasurementCastState";
    }
    return "UnknownState";
}

EdgeFsm::EdgeFsm(const FsmConfig& cfg, FsmCallbacks callbacks) noexcept
    : cfg_(cfg), cb_(std::move(callbacks)), detector_(cfg.stability_cfg) {
    if (cfg_.max_retries < 1) {
        cfg_.max_retries = 1;
    }
}

void EdgeFsm::reset() noexcept {
    detector_.reset();
    set_state(FsmState::IdleState);
}

void EdgeFsm::set_state(FsmState next) noexcept {
    if (state_ == next) {
        return;
    }
    state_ = next;
    if (cb_.on_state_change) {
        cb_.on_state_change(next);
    }
}

void EdgeFsm::emit_feedback(FeedbackEvent event) noexcept {
    if (cb_.feedback) {
        cb_.feedback(event);
    }
}

void EdgeFsm::sleep_ms(uint32_t ms) noexcept {
    if (ms > 0 && cb_.sleep_ms) {
        cb_.sleep_ms(ms);
    }
}

std::optional<WeighInOutcome> EdgeFsm::on_weight_sample(double filtered_weight_kg) noexcept {
    const WeightStabilityDetector::State det_state = detector_.update(filtered_weight_kg);

    switch (det_state) {
        case WeightStabilityDetector::State::kIdle:
            set_state(FsmState::IdleState);
            return std::nullopt;

        case WeightStabilityDetector::State::kMeasuring:
            if (state_ != FsmState::WeightMeasuringState) {
                set_state(FsmState::WeightMeasuringState);
                emit_feedback(FeedbackEvent::kWeighingStarted);
            }
            return std::nullopt;

        case WeightStabilityDetector::State::kStabilized: {
            set_state(FsmState::WeightStabilizedState);
            emit_feedback(FeedbackEvent::kWeightStabilized);
            WeighInOutcome outcome = run_weigh_in_session(detector_.stabilized_weight_kg());
            detector_.acknowledge_session_complete();
            set_state(FsmState::IdleState);
            return outcome;
        }

        case WeightStabilityDetector::State::kWaitingUnload:
            set_state(FsmState::IdleState);
            return std::nullopt;
    }

    return std::nullopt;
}

WeighInOutcome EdgeFsm::run_weigh_in_session(double stabilized_weight_kg) noexcept {
    WeighInOutcome outcome;
    outcome.weight_kg = clamp_and_round_kg(stabilized_weight_kg);

    if (state_ != FsmState::WeightStabilizedState) {
        set_state(FsmState::WeightStabilizedState);
    }

    for (int attempt = 1; attempt <= cfg_.max_retries; ++attempt) {
        outcome.attempts_used = attempt;

        set_state(FsmState::FaceDetectionState);
        EmbeddingCapture cap;
        if (cb_.embedder) {
            cap = cb_.embedder();
        } else {
            cap.error_reason = "EMBEDDER_UNAVAILABLE";
        }

        if (!cap.face_detected) {
            outcome.failure_reason = cap.error_reason.empty() ? "NO_FACE_DETECTED" : cap.error_reason;
            if (attempt < cfg_.max_retries) {
                emit_feedback(FeedbackEvent::kRetryPrompt);
                sleep_ms(cfg_.retry_delay_ms);
                continue;
            }
            emit_feedback(FeedbackEvent::kMatchFailed);
            break;
        }

        set_state(FsmState::FaceFeatureExtractionState);
        if (!cap.ok || cap.embedding.size() != kExpectedEmbeddingSize) {
            outcome.failure_reason =
                cap.error_reason.empty() ? "EMBEDDING_EXTRACTION_FAILED" : cap.error_reason;
            if (attempt < cfg_.max_retries) {
                emit_feedback(FeedbackEvent::kRetryPrompt);
                sleep_ms(cfg_.retry_delay_ms);
                continue;
            }
            emit_feedback(FeedbackEvent::kMatchFailed);
            break;
        }

        set_state(FsmState::MeasurementCastState);

        const std::string corr_id = cb_.generate_correlation_id
                                        ? cb_.generate_correlation_id()
                                        : ("corr-" + std::to_string(attempt));
        const std::string measured_at = cb_.current_utc_iso8601
                                            ? cb_.current_utc_iso8601()
                                            : std::string("1970-01-01T00:00:00Z");
        outcome.correlation_id = corr_id;

        UnprofiledPayload payload;
        payload.correlation_id = corr_id;
        payload.weight_kg = outcome.weight_kg;
        payload.measured_at_iso = measured_at;
        payload.embedding = std::move(cap.embedding);

        const bool published = cb_.publish_unprofiled ? cb_.publish_unprofiled(payload) : false;
        if (!published) {
            outcome.failure_reason = "MQTT_PUBLISH_FAILED";
            if (attempt < cfg_.max_retries) {
                emit_feedback(FeedbackEvent::kRetryPrompt);
                sleep_ms(cfg_.retry_delay_ms);
                continue;
            }
            emit_feedback(FeedbackEvent::kMatchFailed);
            break;
        }

        const AckResult ack = cb_.wait_ack
                                  ? cb_.wait_ack(corr_id, cfg_.ack_timeout_ms)
                                  : AckResult{};

        if (ack.status == AckStatus::kProfiled) {
            outcome.matched = true;
            outcome.profile_id = ack.profiled.profile_id;
            outcome.profile_name = ack.profiled.profile_name;
            outcome.measurement_id = ack.profiled.measurement_id;
            outcome.cosine_distance = ack.profiled.cosine_distance;
            outcome.best_distance.reset();
            outcome.failure_reason.clear();
            emit_feedback(FeedbackEvent::kMatchSuccess);
            set_state(FsmState::IdleState);
            return outcome;
        }

        if (ack.status == AckStatus::kFailed) {
            outcome.failure_reason = ack.failed.reason.empty() ? "MATCH_FAILED" : ack.failed.reason;
            outcome.best_distance = ack.failed.best_distance;
            if (!ack.failed.retry_allowed || attempt >= cfg_.max_retries) {
                emit_feedback(FeedbackEvent::kMatchFailed);
                break;
            }
            emit_feedback(FeedbackEvent::kRetryPrompt);
            sleep_ms(cfg_.retry_delay_ms);
            continue;
        }

        outcome.failure_reason = "ACK_TIMEOUT";
        if (attempt < cfg_.max_retries) {
            emit_feedback(FeedbackEvent::kRetryPrompt);
            sleep_ms(cfg_.retry_delay_ms);
            continue;
        }
        emit_feedback(FeedbackEvent::kMatchFailed);
        break;
    }

    set_state(FsmState::IdleState);
    return outcome;
}

}  // namespace smartscale
