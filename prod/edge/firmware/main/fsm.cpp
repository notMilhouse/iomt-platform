#include "fsm.hpp"

#include <utility>

namespace smartscale {

const char* fsm_state_name(FsmState state) noexcept {
    switch (state) {
        case FsmState::kIdle:
            return "IDLE";
        case FsmState::kMeasuring:
            return "MEASURING";
        case FsmState::kStabilized:
            return "STABILIZED";
        case FsmState::kCapturingFace:
            return "CAPTURING_FACE";
        case FsmState::kExtractingEmbedding:
            return "EXTRACTING_EMBEDDING";
        case FsmState::kAwaitingAck:
            return "AWAITING_ACK";
        case FsmState::kEnrolling:
            return "ENROLLING";
    }
    return "UNKNOWN";
}

EdgeFsm::EdgeFsm(const FsmConfig& cfg, FsmCallbacks callbacks) noexcept
    : cfg_(cfg), cb_(std::move(callbacks)), detector_(cfg.stability_cfg) {
    if (cfg_.max_retries < 1) {
        cfg_.max_retries = 1;
    }
}

void EdgeFsm::reset() noexcept {
    detector_.reset();
    set_state(FsmState::kIdle);
}

void EdgeFsm::set_state(FsmState next) noexcept {
    if (state_ != next) {
        state_ = next;
        if (cb_.on_state_change) {
            cb_.on_state_change(next);
        }
    }
}

void EdgeFsm::emit_feedback(FeedbackEvent event) noexcept {
    if (cb_.feedback) {
        cb_.feedback(event);
    }
}

void EdgeFsm::sleep_ms(uint32_t ms) noexcept {
    if (cb_.sleep_ms && ms > 0) {
        cb_.sleep_ms(ms);
    }
}

std::optional<WeighInOutcome> EdgeFsm::on_weight_sample(double filtered_weight_kg) noexcept {
    const auto prev = detector_.state();
    const auto next = detector_.update(filtered_weight_kg);

    if (prev == WeightStabilityDetector::State::kIdle &&
        next == WeightStabilityDetector::State::kMeasuring) {
        set_state(FsmState::kMeasuring);
        emit_feedback(FeedbackEvent::kWeighingStarted);
        return std::nullopt;
    }

    if (prev == WeightStabilityDetector::State::kMeasuring &&
        next == WeightStabilityDetector::State::kIdle) {
        set_state(FsmState::kIdle);
        return std::nullopt;
    }

    if (next == WeightStabilityDetector::State::kStabilized) {
        const double locked_weight = detector_.stabilized_weight_kg();
        WeighInOutcome outcome = run_weigh_in_session(locked_weight);
        detector_.acknowledge_session_complete();
        return outcome;
    }

    return std::nullopt;
}

WeighInOutcome EdgeFsm::run_weigh_in_session(double stabilized_weight_kg) noexcept {
    WeighInOutcome outcome;
    outcome.weight_kg = clamp_and_round_kg(stabilized_weight_kg);
    outcome.correlation_id = cb_.generate_correlation_id ? cb_.generate_correlation_id() : "00000000-0000-4000-8000-000000000000";
    const std::string measured_at = cb_.current_utc_iso8601 ? cb_.current_utc_iso8601() : "1970-01-01T00:00:00Z";

    set_state(FsmState::kStabilized);
    emit_feedback(FeedbackEvent::kWeightStabilized);

    for (int attempt = 1; attempt <= cfg_.max_retries; ++attempt) {
        outcome.attempts_used = attempt;
        set_state(FsmState::kCapturingFace);

        if (!cb_.embedder) {
            outcome.failure_reason = "EMBEDDER_UNAVAILABLE";
            emit_feedback(FeedbackEvent::kMatchFailed);
            set_state(FsmState::kIdle);
            return outcome;
        }

        const EmbeddingCapture capture = cb_.embedder();
        if (!capture.face_detected || !capture.ok || capture.embedding.empty()) {
            const std::string reason = capture.error_reason.empty() ? "NO_FACE_DETECTED" : capture.error_reason;
            if (attempt < cfg_.max_retries) {
                emit_feedback(FeedbackEvent::kRetryPrompt);
                sleep_ms(cfg_.retry_delay_ms);
                continue;
            }
            outcome.failure_reason = reason;
            emit_feedback(FeedbackEvent::kMatchFailed);
            set_state(FsmState::kIdle);
            return outcome;
        }

        set_state(FsmState::kExtractingEmbedding);

        UnprofiledPayload payload;
        payload.correlation_id = outcome.correlation_id;
        payload.device_id = cfg_.device_id;
        payload.cluster_id = cfg_.cluster_id;
        payload.attempt = attempt;
        payload.weight_kg = outcome.weight_kg;
        payload.measured_at_iso = measured_at;
        payload.model_version = capture.model_version;
        payload.embedding = capture.embedding;

        const bool published = cb_.publish_unprofiled ? cb_.publish_unprofiled(payload) : false;
        if (!published) {
            if (attempt < cfg_.max_retries) {
                emit_feedback(FeedbackEvent::kRetryPrompt);
                sleep_ms(cfg_.retry_delay_ms);
                continue;
            }
            outcome.failure_reason = "MQTT_PUBLISH_FAILED";
            emit_feedback(FeedbackEvent::kMatchFailed);
            set_state(FsmState::kIdle);
            return outcome;
        }

        set_state(FsmState::kAwaitingAck);

        const AckResult ack = cb_.wait_ack
            ? cb_.wait_ack(outcome.correlation_id, cfg_.ack_timeout_ms)
            : AckResult{AckStatus::kTimeout, {}, {}};

        if (ack.status == AckStatus::kProfiled) {
            outcome.matched = true;
            outcome.profile_id = ack.profiled.profile_id;
            outcome.profile_name = ack.profiled.profile_name;
            outcome.cosine_distance = ack.profiled.cosine_distance;
            emit_feedback(FeedbackEvent::kMatchSuccess);
            set_state(FsmState::kIdle);
            return outcome;
        }

        if (ack.status == AckStatus::kFailed) {
            outcome.failure_reason = ack.failed.reason.empty() ? "MATCH_FAILED" : ack.failed.reason;
            if (ack.failed.retry_allowed && attempt < cfg_.max_retries) {
                emit_feedback(FeedbackEvent::kRetryPrompt);
                sleep_ms(cfg_.retry_delay_ms);
                continue;
            }
            emit_feedback(FeedbackEvent::kMatchFailed);
            set_state(FsmState::kIdle);
            return outcome;
        }

        // AckStatus::kTimeout -> transition directly back to IDLE per edge FSM contract.
        outcome.failure_reason = "ACK_TIMEOUT";
        emit_feedback(FeedbackEvent::kMatchFailed);
        set_state(FsmState::kIdle);
        return outcome;
    }

    emit_feedback(FeedbackEvent::kMatchFailed);
    set_state(FsmState::kIdle);
    return outcome;
}

EnrollOutcome EdgeFsm::run_enrollment_session(const std::string& profile_id, int target_samples) noexcept {
    EnrollOutcome result;
    result.profile_id = profile_id;

    if (profile_id.empty()) {
        result.error_reason = "INVALID_PROFILE_ID";
        emit_feedback(FeedbackEvent::kEnrollFailed);
        return result;
    }
    if (target_samples < 1) {
        target_samples = 1;
    }
    if (!cb_.embedder || !cb_.publish_enroll) {
        result.error_reason = "ENROLL_CALLBACKS_UNAVAILABLE";
        emit_feedback(FeedbackEvent::kEnrollFailed);
        return result;
    }

    set_state(FsmState::kEnrolling);

    const int max_attempts = target_samples * 2;
    int captured = 0;

    for (int attempt = 0; attempt < max_attempts && captured < target_samples; ++attempt) {
        const EmbeddingCapture cap = cb_.embedder();
        if (!cap.ok || !cap.face_detected || cap.embedding.empty()) {
            emit_feedback(FeedbackEvent::kRetryPrompt);
            sleep_ms(cfg_.enroll_sample_delay_ms);
            continue;
        }

        EnrollSamplePayload sample;
        sample.profile_id = profile_id;
        sample.device_id = cfg_.device_id;
        sample.cluster_id = cfg_.cluster_id;
        sample.sample_index = captured + 1;
        sample.total_samples = target_samples;
        sample.model_version = cap.model_version;
        sample.embedding = cap.embedding;
        sample.timestamp_iso = cb_.current_utc_iso8601 ? cb_.current_utc_iso8601() : "";

        if (!cb_.publish_enroll(sample)) {
            result.error_reason = "ENROLL_PUBLISH_FAILED";
            result.samples_published = captured;
            emit_feedback(FeedbackEvent::kEnrollFailed);
            set_state(FsmState::kIdle);
            return result;
        }

        ++captured;
        emit_feedback(FeedbackEvent::kEnrollSampleCaptured);
        if (captured < target_samples) {
            sleep_ms(cfg_.enroll_sample_delay_ms);
        }
    }

    result.samples_published = captured;
    result.ok = (captured == target_samples);
    if (result.ok) {
        emit_feedback(FeedbackEvent::kEnrollComplete);
    } else {
        result.error_reason = "INSUFFICIENT_FACE_SAMPLES";
        emit_feedback(FeedbackEvent::kEnrollFailed);
    }

    set_state(FsmState::kIdle);
    return result;
}

}  // namespace smartscale
