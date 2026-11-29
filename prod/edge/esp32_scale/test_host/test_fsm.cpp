#include <cmath>
#include <cstdlib>
#include <iostream>
#include <string>
#include <vector>

#include "fsm.hpp"

namespace {

int g_failures = 0;

#define EXPECT_TRUE(cond)                                                              \
    do {                                                                               \
        if (!(cond)) {                                                                 \
            std::cerr << "[FAIL] " << __FILE__ << ":" << __LINE__ << ": " #cond "\n";  \
            ++g_failures;                                                              \
        }                                                                              \
    } while (0)

std::vector<float> make_unit_embedding() {
    std::vector<float> emb(smartscale::kExpectedEmbeddingSize, 0.0f);
    emb[0] = 1.0f;
    return emb;
}

smartscale::FsmConfig make_fast_config() {
    smartscale::FsmConfig cfg;
    cfg.max_retries = 3;
    cfg.ack_timeout_ms = 2000;
    cfg.retry_delay_ms = 0;
    cfg.stability_cfg.trigger_threshold_kg = 1.0;
    cfg.stability_cfg.stability_tolerance_kg = 0.05;
    cfg.stability_cfg.stability_window_samples = 3;
    cfg.stability_cfg.unload_threshold_kg = 0.5;
    cfg.stability_cfg.unload_window_samples = 3;
    return cfg;
}

void test_full_six_state_transition_and_unload_guard() {
    std::vector<smartscale::FsmState> trace;
    std::vector<smartscale::FeedbackEvent> feedback;
    int publish_calls = 0;

    smartscale::FsmCallbacks cb;
    cb.embedder = []() {
        smartscale::EmbeddingCapture cap;
        cap.ok = true;
        cap.face_detected = true;
        cap.embedding = make_unit_embedding();
        cap.confidence = 0.94f;
        return cap;
    };
    cb.publish_unprofiled = [&](const smartscale::UnprofiledPayload& payload) {
        ++publish_calls;
        EXPECT_TRUE(payload.embedding.size() == smartscale::kExpectedEmbeddingSize);
        EXPECT_TRUE(std::fabs(payload.weight_kg - 72.40) < 1e-6);
        EXPECT_TRUE(payload.measured_at_iso == "2026-11-29T12:00:00Z");
        return true;
    };
    cb.wait_ack = [](const std::string& corr_id, uint32_t) {
        smartscale::AckResult res;
        res.status = smartscale::AckStatus::kProfiled;
        res.profiled.correlation_id = corr_id;
        res.profiled.profile_id = "prof-1";
        res.profiled.profile_name = "Alice";
        res.profiled.measurement_id = "meas-42";
        res.profiled.weight_kg = 72.40;
        res.profiled.cosine_distance = 0.11;
        return res;
    };
    cb.feedback = [&](smartscale::FeedbackEvent ev) { feedback.push_back(ev); };
    cb.generate_correlation_id = []() { return std::string("uuid-1"); };
    cb.current_utc_iso8601 = []() { return std::string("2026-11-29T12:00:00Z"); };
    cb.on_state_change = [&](smartscale::FsmState st) { trace.push_back(st); };

    smartscale::EdgeFsm fsm(make_fast_config(), cb);
    EXPECT_TRUE(fsm.state() == smartscale::FsmState::IdleState);
    EXPECT_TRUE(std::string(smartscale::fsm_state_name(fsm.state())) == "IdleState");

    // Feed 3 stable samples -> triggers full 6-state sequence
    EXPECT_TRUE(!fsm.on_weight_sample(72.40).has_value());
    EXPECT_TRUE(fsm.state() == smartscale::FsmState::WeightMeasuringState);
    EXPECT_TRUE(!fsm.on_weight_sample(72.41).has_value());
    const auto outcome = fsm.on_weight_sample(72.39);
    EXPECT_TRUE(outcome.has_value());
    EXPECT_TRUE(outcome->matched);
    EXPECT_TRUE(outcome->attempts_used == 1);
    EXPECT_TRUE(outcome->profile_id == "prof-1");
    EXPECT_TRUE(outcome->profile_name == "Alice");
    EXPECT_TRUE(outcome->measurement_id == "meas-42");
    EXPECT_TRUE(publish_calls == 1);
    EXPECT_TRUE(fsm.state() == smartscale::FsmState::IdleState);

    // Exact 6-state lifecycle sequence observed
    const std::vector<smartscale::FsmState> expected_trace = {
        smartscale::FsmState::WeightMeasuringState,
        smartscale::FsmState::WeightStabilizedState,
        smartscale::FsmState::FaceDetectionState,
        smartscale::FsmState::FaceFeatureExtractionState,
        smartscale::FsmState::MeasurementCastState,
        smartscale::FsmState::IdleState,
    };
    EXPECT_TRUE(trace == expected_trace);

    // Staying on the scale must NOT trigger a second weigh-in before unloading
    for (int i = 0; i < 6; ++i) {
        EXPECT_TRUE(!fsm.on_weight_sample(72.40).has_value());
    }
    EXPECT_TRUE(publish_calls == 1);

    // Step off for 3 samples -> detector returns to kIdle and allows next weigh-in
    for (int i = 0; i < 3; ++i) {
        EXPECT_TRUE(!fsm.on_weight_sample(0.0).has_value());
    }
    EXPECT_TRUE(!fsm.on_weight_sample(72.40).has_value());
    EXPECT_TRUE(!fsm.on_weight_sample(72.40).has_value());
    const auto second = fsm.on_weight_sample(72.40);
    EXPECT_TRUE(second.has_value());
    EXPECT_TRUE(second->matched);
    EXPECT_TRUE(publish_calls == 2);
}

void test_retry_on_failed_unprofiled_then_succeed() {
    int attempt_counter = 0;
    int retry_feedback_count = 0;

    smartscale::FsmCallbacks cb;
    cb.embedder = []() {
        smartscale::EmbeddingCapture cap;
        cap.ok = true;
        cap.face_detected = true;
        cap.embedding = make_unit_embedding();
        return cap;
    };
    cb.publish_unprofiled = [](const smartscale::UnprofiledPayload&) { return true; };
    cb.wait_ack = [&](const std::string& corr_id, uint32_t) {
        ++attempt_counter;
        smartscale::AckResult res;
        if (attempt_counter < 3) {
            res.status = smartscale::AckStatus::kFailed;
            res.failed.correlation_id = corr_id;
            res.failed.reason = "NO_PROFILE_MATCH";
            res.failed.best_distance = 0.58;
            res.failed.retry_allowed = true;
        } else {
            res.status = smartscale::AckStatus::kProfiled;
            res.profiled.correlation_id = corr_id;
            res.profiled.profile_id = "prof-7";
            res.profiled.profile_name = "Bob";
            res.profiled.measurement_id = "meas-99";
            res.profiled.weight_kg = 81.20;
            res.profiled.cosine_distance = 0.19;
        }
        return res;
    };
    cb.feedback = [&](smartscale::FeedbackEvent ev) {
        if (ev == smartscale::FeedbackEvent::kRetryPrompt) {
            ++retry_feedback_count;
        }
    };
    cb.generate_correlation_id = [&]() { return "corr-" + std::to_string(attempt_counter + 1); };
    cb.current_utc_iso8601 = []() { return std::string("2026-11-29T12:05:00Z"); };

    smartscale::EdgeFsm fsm(make_fast_config(), cb);
    const auto outcome = fsm.run_weigh_in_session(81.20);
    EXPECT_TRUE(outcome.matched);
    EXPECT_TRUE(outcome.attempts_used == 3);
    EXPECT_TRUE(outcome.profile_id == "prof-7");
    EXPECT_TRUE(outcome.measurement_id == "meas-99");
    EXPECT_TRUE(retry_feedback_count == 2);
    EXPECT_TRUE(fsm.state() == smartscale::FsmState::IdleState);
}

void test_exhaust_three_retries_and_halt_when_retry_disallowed() {
    // Case A: 3 consecutive retryAllowed=true failures exhaust retries
    int calls_a = 0;
    smartscale::FsmCallbacks cb_a;
    cb_a.embedder = []() {
        smartscale::EmbeddingCapture cap;
        cap.ok = true;
        cap.face_detected = true;
        cap.embedding = make_unit_embedding();
        return cap;
    };
    cb_a.publish_unprofiled = [](const smartscale::UnprofiledPayload&) { return true; };
    cb_a.wait_ack = [&](const std::string& corr_id, uint32_t) {
        ++calls_a;
        smartscale::AckResult res;
        res.status = smartscale::AckStatus::kFailed;
        res.failed.correlation_id = corr_id;
        res.failed.reason = "NO_PROFILE_MATCH";
        res.failed.best_distance = 0.67;
        res.failed.retry_allowed = true;
        return res;
    };
    smartscale::EdgeFsm fsm_a(make_fast_config(), cb_a);
    const auto out_a = fsm_a.run_weigh_in_session(65.00);
    EXPECT_TRUE(!out_a.matched);
    EXPECT_TRUE(out_a.attempts_used == 3);
    EXPECT_TRUE(calls_a == 3);
    EXPECT_TRUE(out_a.failure_reason == "NO_PROFILE_MATCH");
    EXPECT_TRUE(out_a.best_distance.has_value());
    EXPECT_TRUE(std::fabs(*out_a.best_distance - 0.67) < 1e-6);

    // Case B: retryAllowed=false terminates immediately on attempt 1
    int calls_b = 0;
    smartscale::FsmCallbacks cb_b = cb_a;
    cb_b.wait_ack = [&](const std::string& corr_id, uint32_t) {
        ++calls_b;
        smartscale::AckResult res;
        res.status = smartscale::AckStatus::kFailed;
        res.failed.correlation_id = corr_id;
        res.failed.reason = "NO_PROFILES_ENROLLED";
        res.failed.retry_allowed = false;
        return res;
    };
    smartscale::EdgeFsm fsm_b(make_fast_config(), cb_b);
    const auto out_b = fsm_b.run_weigh_in_session(65.00);
    EXPECT_TRUE(!out_b.matched);
    EXPECT_TRUE(out_b.attempts_used == 1);
    EXPECT_TRUE(calls_b == 1);
    EXPECT_TRUE(out_b.failure_reason == "NO_PROFILES_ENROLLED");
}

void test_face_detection_and_extraction_failure_paths() {
    // No face detected never enters FaceFeatureExtractionState or MeasurementCastState
    std::vector<smartscale::FsmState> trace;
    smartscale::FsmCallbacks cb;
    cb.embedder = []() {
        smartscale::EmbeddingCapture cap;
        cap.ok = false;
        cap.face_detected = false;
        cap.error_reason = "NO_FACE_DETECTED";
        return cap;
    };
    cb.on_state_change = [&](smartscale::FsmState st) { trace.push_back(st); };

    smartscale::EdgeFsm fsm(make_fast_config(), cb);
    const auto out = fsm.run_weigh_in_session(60.0);
    EXPECT_TRUE(!out.matched);
    EXPECT_TRUE(out.attempts_used == 3);
    EXPECT_TRUE(out.failure_reason == "NO_FACE_DETECTED");
    for (smartscale::FsmState st : trace) {
        EXPECT_TRUE(st != smartscale::FsmState::FaceFeatureExtractionState);
        EXPECT_TRUE(st != smartscale::FsmState::MeasurementCastState);
    }

    // Face detected but wrong embedding length fails in FaceFeatureExtractionState
    bool entered_extraction = false;
    bool entered_cast = false;
    smartscale::FsmCallbacks cb_bad_dim;
    cb_bad_dim.embedder = []() {
        smartscale::EmbeddingCapture cap;
        cap.ok = true;
        cap.face_detected = true;
        cap.embedding = {0.5f, 0.5f};  // invalid dimension (not 512)
        return cap;
    };
    cb_bad_dim.on_state_change = [&](smartscale::FsmState st) {
        if (st == smartscale::FsmState::FaceFeatureExtractionState) {
            entered_extraction = true;
        }
        if (st == smartscale::FsmState::MeasurementCastState) {
            entered_cast = true;
        }
    };

    smartscale::EdgeFsm fsm_bad_dim(make_fast_config(), cb_bad_dim);
    const auto out_bad = fsm_bad_dim.run_weigh_in_session(60.0);
    EXPECT_TRUE(!out_bad.matched);
    EXPECT_TRUE(out_bad.attempts_used == 3);
    EXPECT_TRUE(entered_extraction);
    EXPECT_TRUE(!entered_cast);
}

}  // namespace

int main() {
    test_full_six_state_transition_and_unload_guard();
    test_retry_on_failed_unprofiled_then_succeed();
    test_exhaust_three_retries_and_halt_when_retry_disallowed();
    test_face_detection_and_extraction_failure_paths();

    if (g_failures > 0) {
        std::cerr << g_failures << " assertion(s) failed\n";
        return EXIT_FAILURE;
    }
    std::cout << "test_fsm: ALL PASSED\n";
    return EXIT_SUCCESS;
}
