#include <cmath>
#include <cstdlib>
#include <iostream>
#include <vector>

#include "face_embedder.hpp"
#include "scale_filter.hpp"

namespace {

int g_failures = 0;

void expect_true(bool cond, const char* expr, int line) {
    if (!cond) {
        std::cerr << "FAIL line " << line << ": " << expr << "\n";
        ++g_failures;
    }
}

void expect_near(double actual, double expected, double eps, const char* expr, int line) {
    if (std::fabs(actual - expected) > eps) {
        std::cerr << "FAIL line " << line << ": " << expr
                  << " actual=" << actual << " expected=" << expected << "\n";
        ++g_failures;
    }
}

#define EXPECT_TRUE(x) expect_true((x), #x, __LINE__)
#define EXPECT_NEAR(a, e, tol) expect_near((a), (e), (tol), #a, __LINE__)

void test_linear_calibration() {
    smartscale::ScaleCalibration cal;
    cal.tare_offset = 50000;
    double factor = 0.0;

    // 75.00 kg reference producing +1,500,000 counts -> 20,000 counts/kg
    EXPECT_TRUE(smartscale::ScaleCalibration::compute_scale_factor(50000, 1550000.0, 75.0, factor));
    EXPECT_NEAR(factor, 20000.0, 1e-6);
    cal.scale_factor = factor;

    EXPECT_NEAR(cal.raw_to_kg(50000.0), 0.0, 1e-9);
    EXPECT_NEAR(cal.raw_to_kg(1550000.0), 75.0, 1e-9);
    EXPECT_NEAR(cal.raw_to_kg(1623000.0), 78.65, 1e-9);

    // Negative drift clamps to 0.0
    EXPECT_NEAR(cal.raw_to_kg(48000.0), 0.0, 1e-9);

    // Invalid reference weight or tiny span rejected
    EXPECT_TRUE(!smartscale::ScaleCalibration::compute_scale_factor(50000, 1550000.0, 0.0, factor));
    EXPECT_TRUE(!smartscale::ScaleCalibration::compute_scale_factor(50000, 50010.0, 10.0, factor));
}

void test_median_moving_average_spike_rejection() {
    smartscale::MedianMovingAverageFilter filter;
    // Prime with steady signal at 1000.0
    for (int i = 0; i < 10; ++i) {
        filter.push(1000.0);
    }
    EXPECT_TRUE(filter.is_primed());
    EXPECT_NEAR(filter.push(1000.0), 1000.0, 1e-6);

    // Inject a massive single-sample ADC glitch (+500,000 counts)
    double after_spike = filter.push(500000.0);
    EXPECT_NEAR(after_spike, 1000.0, 1e-6);

    // Follow-up normal sample remains clean
    EXPECT_NEAR(filter.push(1000.0), 1000.0, 1e-6);
}

void test_stability_detector_and_unload_guard() {
    smartscale::WeightStabilityDetector::Config cfg;
    cfg.trigger_threshold_kg = 1.00;
    cfg.stability_tolerance_kg = 0.05;
    cfg.stability_window_samples = 10;
    cfg.unload_threshold_kg = 0.50;
    cfg.unload_window_samples = 20;

    smartscale::WeightStabilityDetector detector(cfg);
    EXPECT_TRUE(detector.state() == smartscale::WeightStabilityDetector::State::kIdle);

    // Below trigger remains idle
    EXPECT_TRUE(detector.update(0.40) == smartscale::WeightStabilityDetector::State::kIdle);

    // Stepping on transitions to measuring; unstable oscillations stay measuring
    EXPECT_TRUE(detector.update(65.00) == smartscale::WeightStabilityDetector::State::kMeasuring);
    EXPECT_TRUE(detector.update(78.90) == smartscale::WeightStabilityDetector::State::kMeasuring);

    // 10 consecutive readings within 0.05 kg lock stabilized
    const double stable_samples[10] = {
        78.64, 78.66, 78.65, 78.65, 78.67,
        78.64, 78.65, 78.66, 78.65, 78.65
    };
    smartscale::WeightStabilityDetector::State last = smartscale::WeightStabilityDetector::State::kMeasuring;
    for (double s : stable_samples) {
        last = detector.update(s);
    }
    EXPECT_TRUE(last == smartscale::WeightStabilityDetector::State::kStabilized);
    EXPECT_NEAR(detector.stabilized_weight_kg(), 78.65, 0.02);

    // Acknowledge session complete -> requires unload before accepting another weigh-in
    detector.acknowledge_session_complete();
    EXPECT_TRUE(detector.state() == smartscale::WeightStabilityDetector::State::kWaitingUnload);

    // Still standing on scale does not re-trigger
    for (int i = 0; i < 15; ++i) {
        EXPECT_TRUE(detector.update(78.65) == smartscale::WeightStabilityDetector::State::kWaitingUnload);
    }

    // 19 unloaded samples are not enough yet
    for (int i = 0; i < 19; ++i) {
        EXPECT_TRUE(detector.update(0.10) == smartscale::WeightStabilityDetector::State::kWaitingUnload);
    }
    // 20th unloaded sample resets to IDLE
    EXPECT_TRUE(detector.update(0.05) == smartscale::WeightStabilityDetector::State::kIdle);
}

void test_l2_normalize_and_face_selection() {
    std::vector<float> vec(smartscale::kEmbeddingDim, 0.0f);
    vec[0] = 3.0f;
    vec[1] = 4.0f;
    EXPECT_TRUE(smartscale::l2_normalize_embedding(vec.data(), vec.size()));
    EXPECT_NEAR(vec[0], 0.6, 1e-5);
    EXPECT_NEAR(vec[1], 0.8, 1e-5);

    double norm_sq = 0.0;
    for (float v : vec) {
        norm_sq += static_cast<double>(v) * static_cast<double>(v);
    }
    EXPECT_NEAR(std::sqrt(norm_sq), 1.0, 1e-5);

    // Zero vector rejected
    std::vector<float> zeros(smartscale::kEmbeddingDim, 0.0f);
    EXPECT_TRUE(!smartscale::l2_normalize_embedding(zeros.data(), zeros.size()));

    // Primary face selection picks largest qualifying candidate
    std::vector<smartscale::FaceBoxCandidate> faces = {
        {0.95f, 0, 0, 30, 30},    // too small (< 48px)
        {0.50f, 0, 0, 120, 120},  // low score (< 0.60)
        {0.85f, 10, 10, 90, 90},  // 80x80 = 6400
        {0.80f, 10, 10, 130, 130} // 120x120 = 14400 (winner)
    };
    EXPECT_TRUE(smartscale::select_primary_face(faces) == 3);
}

}  // namespace

int main() {
    test_linear_calibration();
    test_median_moving_average_spike_rejection();
    test_stability_detector_and_unload_guard();
    test_l2_normalize_and_face_selection();
    if (g_failures > 0) {
        std::cerr << g_failures << " assertion(s) failed\n";
        return EXIT_FAILURE;
    }
    std::cout << "test_scale_filter: ALL PASSED\n";
    return EXIT_SUCCESS;
}
