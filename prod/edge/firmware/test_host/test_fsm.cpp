#include <cmath>
#include <cstdlib>
#include <iostream>
#include <string>
#include <vector>

#include "fsm.hpp"

namespace {

int g_failures = 0;

void expect_true(bool cond, const char* expr, int line) {
    if (!cond) {
        std::cerr << "FAIL line " << line << ": " << expr << "\n";
        ++g_failures;
    }
}

#define EXPECT_TRUE(x) expect_true((x), #x, __LINE__)

smartscale::EmbeddingCapture make_valid_capture() {
    smartscale::EmbeddingCapture cap;
    cap.ok = true;
    cap.face_detected = true;
    cap.embedding.assign(512, 0.0f);
    cap.embedding[0] = 1.0f;
    cap.model_version = "espdl:mfn_s8:v1";
    cap.confidence = 0.92f;
    return cap;
}

void test_happy_path_attempt_1() {
    smartscale::FsmConfig cfg;
    cfg.max_retries = 3;
    cfg.retry_delay_ms = 0;

    std::vector<smartscale::FsmState> visited;
    std::vector<smartscale::FeedbackEvent> feedback;
    int published = 0;

    smartscale::FsmCallbacks cb;
    cb.embedder = []() { return make_valid_capture(); };
    cb.publish_unprofiled = [&](const smartscale::UnprofiledPayload& p) {
        ++published;
        EXPECT_TRUE(p.correlation_id == "corr-happy");
        EXPECT_TRUE(p.attempt == 1);
        EXPECT_TRUE(std::fabs(p.weight_kg - 78.65) < 1e-4);
        return true;
    };
    cb.wait_ack = [](const std::string& corr, uint32_t) {
        smartscale::AckResult res;
        res.status = smartscale::AckStatus::kProfiled;
        res.profiled.correlation_id = corr;
        res.profiled.profile_id = "prof-1";
        res.profiled.profile_name = "Gabriel";
        res.profiled.weight_kg = 78.65;
        res.profiled.cosine_distance = 0.11;
        return res;
    };
    cb.feedback = [&](smartscale::FeedbackEvent ev) { feedback.push_back(ev); };
    cb.sleep_ms = [](uint32_t) {};
    cb.generate_correlation_id = []() { return std::string("corr-happy"); };
    cb.current_utc_iso8601 = []() { return std::string("2026-11-29T00:00:00Z"); };
    cb.on_state_change = [&](smartscale::FsmState st) { visited.push_back(st); };

    smartscale::EdgeFsm fsm(cfg, cb);
    smartscale::WeighInOutcome out = fsm.run_weigh_in_session(78.65);

    EXPECT_TRUE(out.matched);
    EXPECT_TRUE(out.attempts_used == 1);
    EXPECT_TRUE(out.profile_name == "Gabriel");
    EXPECT_TRUE(published == 1);
    EXPECT_TRUE(fsm.state() == smartscale::FsmState::kIdle);
    EXPECT_TRUE(!feedback.empty() && feedback.back() == smartscale::FeedbackEvent::kMatchSuccess);
}

void test_retry_succeeds_on_attempt_2_same_correlation_id() {
    smartscale::FsmConfig cfg;
    cfg.max_retries = 3;
    cfg.retry_delay_ms = 0;

    std::vector<int> attempts_seen;
    std::vector<std::string> corrs_seen;

    smartscale::FsmCallbacks cb;
    cb.embedder = []() { return make_valid_capture(); };
    cb.publish_unprofiled = [&](const smartscale::UnprofiledPayload& p) {
        attempts_seen.push_back(p.attempt);
        corrs_seen.push_back(p.correlation_id);
        return true;
    };
    cb.wait_ack = [&](const std::string& corr, uint32_t) {
        smartscale::AckResult res;
        if (attempts_seen.size() == 1) {
            res.status = smartscale::AckStatus::kFailed;
            res.failed.correlation_id = corr;
            res.failed.reason = "NO_PROFILE_MATCH";
            res.failed.retry_allowed = true;
        } else {
            res.status = smartscale::AckStatus::kProfiled;
            res.profiled.correlation_id = corr;
            res.profiled.profile_id = "prof-1";
            res.profiled.profile_name = "Gabriel";
            res.profiled.weight_kg = 80.10;
            res.profiled.cosine_distance = 0.22;
        }
        return res;
    };
    cb.sleep_ms = [](uint32_t) {};
    cb.generate_correlation_id = []() { return std::string("corr-retry"); };
    cb.current_utc_iso8601 = []() { return std::string("2026-11-29T00:00:00Z"); };

    smartscale::EdgeFsm fsm(cfg, cb);
    smartscale::WeighInOutcome out = fsm.run_weigh_in_session(80.10);

    EXPECT_TRUE(out.matched);
    EXPECT_TRUE(out.attempts_used == 2);
    EXPECT_TRUE(attempts_seen.size() == 2 && attempts_seen[0] == 1 && attempts_seen[1] == 2);
    EXPECT_TRUE(corrs_seen[0] == "corr-retry" && corrs_seen[1] == "corr-retry");
}

void test_retry_exhaustion_and_non_retryable_stop() {
    smartscale::FsmConfig cfg;
    cfg.max_retries = 3;
    cfg.retry_delay_ms = 0;

    int publish_count = 0;
    smartscale::FsmCallbacks cb;
    cb.embedder = []() { return make_valid_capture(); };
    cb.publish_unprofiled = [&](const smartscale::UnprofiledPayload&) {
        ++publish_count;
        return true;
    };
    cb.wait_ack = [](const std::string& corr, uint32_t) {
        smartscale::AckResult res;
        res.status = smartscale::AckStatus::kFailed;
        res.failed.correlation_id = corr;
        res.failed.reason = "NO_PROFILE_MATCH";
        res.failed.retry_allowed = true;
        return res;
    };
    cb.sleep_ms = [](uint32_t) {};
    cb.generate_correlation_id = []() { return std::string("corr-exhaust"); };
    cb.current_utc_iso8601 = []() { return std::string("2026-11-29T00:00:00Z"); };

    smartscale::EdgeFsm fsm(cfg, cb);
    smartscale::WeighInOutcome out = fsm.run_weigh_in_session(75.00);
    EXPECT_TRUE(!out.matched);
    EXPECT_TRUE(publish_count == 3);
    EXPECT_TRUE(out.failure_reason == "NO_PROFILE_MATCH");

    // Non-retryable failure stops immediately on attempt 1
    publish_count = 0;
    cb.wait_ack = [](const std::string& corr, uint32_t) {
        smartscale::AckResult res;
        res.status = smartscale::AckStatus::kFailed;
        res.failed.correlation_id = corr;
        res.failed.reason = "MODEL_VERSION_MISMATCH";
        res.failed.retry_allowed = false;
        return res;
    };
    smartscale::EdgeFsm fsm2(cfg, cb);
    smartscale::WeighInOutcome out2 = fsm2.run_weigh_in_session(75.00);
    EXPECT_TRUE(!out2.matched);
    EXPECT_TRUE(publish_count == 1);
    EXPECT_TRUE(out2.failure_reason == "MODEL_VERSION_MISMATCH");
}

void test_timeout_and_enrollment_mode() {
    smartscale::FsmConfig cfg;
    cfg.max_retries = 2;
    cfg.retry_delay_ms = 0;
    cfg.enroll_sample_delay_ms = 0;

    int enroll_published = 0;
    smartscale::FsmCallbacks cb;
    cb.embedder = []() { return make_valid_capture(); };
    cb.publish_unprofiled = [](const smartscale::UnprofiledPayload&) { return true; };
    cb.wait_ack = [](const std::string&, uint32_t) {
        smartscale::AckResult res;
        res.status = smartscale::AckStatus::kTimeout;
        return res;
    };
    cb.publish_enroll = [&](const smartscale::EnrollSamplePayload& sample) {
        ++enroll_published;
        EXPECT_TRUE(sample.profile_id == "prof-42");
        EXPECT_TRUE(sample.sample_index == enroll_published);
        return true;
    };
    cb.sleep_ms = [](uint32_t) {};
    cb.generate_correlation_id = []() { return std::string("corr-timeout"); };
    cb.current_utc_iso8601 = []() { return std::string("2026-11-29T00:00:00Z"); };

    smartscale::EdgeFsm fsm(cfg, cb);
    smartscale::WeighInOutcome out = fsm.run_weigh_in_session(82.00);
    EXPECT_TRUE(!out.matched);
    EXPECT_TRUE(out.failure_reason == "ACK_TIMEOUT");

    smartscale::EnrollOutcome enroll = fsm.run_enrollment_session("prof-42", 3);
    EXPECT_TRUE(enroll.ok);
    EXPECT_TRUE(enroll.samples_published == 3);
    EXPECT_TRUE(fsm.state() == smartscale::FsmState::kIdle);
}

}  // namespace

int main() {
    test_happy_path_attempt_1();
    test_retry_succeeds_on_attempt_2_same_correlation_id();
    test_retry_exhaustion_and_non_retryable_stop();
    test_timeout_and_enrollment_mode();
    if (g_failures > 0) {
        std::cerr << g_failures << " assertion(s) failed\n";
        return EXIT_FAILURE;
    }
    std::cout << "test_fsm: ALL PASSED\n";
    return EXIT_SUCCESS;
}
