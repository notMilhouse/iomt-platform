#include <array>
#include <cmath>
#include <cstdlib>
#include <iostream>
#include <limits>
#include <vector>

#include "camera_pins.hpp"
#include "face_embedder.hpp"
#include "scale_filter.hpp"

namespace {

int g_failures = 0;

#define EXPECT_TRUE(cond)                                                              \
    do {                                                                               \
        if (!(cond)) {                                                                 \
            std::cerr << "[FAIL] " << __FILE__ << ":" << __LINE__ << ": " #cond "\n";  \
            ++g_failures;                                                              \
        }                                                                              \
    } while (0)

#define EXPECT_NEAR(actual, expected, tol)                                             \
    do {                                                                               \
        const double _a = static_cast<double>(actual);                                 \
        const double _e = static_cast<double>(expected);                               \
        if (!std::isfinite(_a) || std::fabs(_a - _e) > (tol)) {                        \
            std::cerr << "[FAIL] " << __FILE__ << ":" << __LINE__                      \
                      << ": expected " << _e << ", got " << _a << "\n";                \
            ++g_failures;                                                              \
        }                                                                              \
    } while (0)

void test_scale_calibration() {
    double factor = 0.0;
    EXPECT_TRUE(smartscale::ScaleCalibration::compute_scale_factor(100000, 325000.0, 10.0, factor));
    EXPECT_NEAR(factor, 22500.0, 1e-6);

    smartscale::ScaleCalibration cal;
    cal.tare_offset = 100000;
    cal.scale_factor = factor;

    // 78.65 kg -> 100000 + 78.65 * 22500 = 1869625
    EXPECT_NEAR(cal.raw_to_kg(1869625.0), 78.65, 1e-6);
    // Negative weight clamps to 0.0 kg
    EXPECT_NEAR(cal.raw_to_kg(90000.0), 0.0, 1e-6);
    // NaN clamps to 0.0 kg
    EXPECT_NEAR(cal.raw_to_kg(std::numeric_limits<double>::quiet_NaN()), 0.0, 1e-6);

    // Reject invalid reference weights and insufficient ADC spans
    double bad_factor = 0.0;
    EXPECT_TRUE(!smartscale::ScaleCalibration::compute_scale_factor(100000, 100050.0, 5.0, bad_factor));
    EXPECT_TRUE(!smartscale::ScaleCalibration::compute_scale_factor(100000, 200000.0, 0.0, bad_factor));
    EXPECT_TRUE(!smartscale::ScaleCalibration::compute_scale_factor(100000, 200000.0, -2.0, bad_factor));

    // Inverted load cell wiring (negative scale factor) works symmetrically
    double neg_factor = 0.0;
    EXPECT_TRUE(smartscale::ScaleCalibration::compute_scale_factor(500000, 275000.0, 10.0, neg_factor));
    EXPECT_NEAR(neg_factor, -22500.0, 1e-6);
    cal.tare_offset = 500000;
    cal.scale_factor = neg_factor;
    EXPECT_NEAR(cal.raw_to_kg(275000.0), 10.0, 1e-6);
}

void test_median_moving_average_spike_rejection() {
    smartscale::MedianMovingAverageFilter filter;
    EXPECT_TRUE(!filter.is_primed());

    double out = 0.0;
    for (int i = 0; i < 6; ++i) {
        out = filter.push(1000.0);
    }
    EXPECT_TRUE(filter.is_primed());
    EXPECT_NEAR(out, 1000.0, 1e-6);

    // Inject a massive single-sample HX711 glitch spike; median stage must reject it completely.
    out = filter.push(9999999.0);
    EXPECT_NEAR(out, 1000.0, 1e-6);

    out = filter.push(1000.0);
    EXPECT_NEAR(out, 1000.0, 1e-6);

    filter.reset();
    EXPECT_TRUE(filter.sample_count() == 0);
    EXPECT_TRUE(!filter.is_primed());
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

    // Below trigger threshold stays idle
    for (int i = 0; i < 5; ++i) {
        EXPECT_TRUE(detector.update(0.20) == smartscale::WeightStabilityDetector::State::kIdle);
    }

    // Noisy ramp-up enters measuring but must not stabilize while delta > 0.05 kg
    const double ramp[] = {15.0, 40.0, 62.5, 71.2, 70.6, 70.1, 70.0, 70.08, 70.01};
    for (double w : ramp) {
        EXPECT_TRUE(detector.update(w) == smartscale::WeightStabilityDetector::State::kMeasuring);
    }

    // 10 consecutive samples within +/-0.05 kg band (70.00..70.04) trigger kStabilized
    const double steady[10] = {70.00, 70.02, 70.04, 70.01, 70.03, 70.02, 70.01, 70.03, 70.02, 70.02};
    smartscale::WeightStabilityDetector::State st = smartscale::WeightStabilityDetector::State::kMeasuring;
    for (double w : steady) {
        st = detector.update(w);
    }
    EXPECT_TRUE(st == smartscale::WeightStabilityDetector::State::kStabilized);
    EXPECT_NEAR(detector.stabilized_weight_kg(), 70.02, 1e-6);

    // Complete session -> enter kWaitingUnload; staying on scale must NOT re-trigger
    detector.acknowledge_session_complete();
    EXPECT_TRUE(detector.state() == smartscale::WeightStabilityDetector::State::kWaitingUnload);

    for (int i = 0; i < 30; ++i) {
        EXPECT_TRUE(detector.update(70.02) == smartscale::WeightStabilityDetector::State::kWaitingUnload);
    }

    // Partial unload (19 samples < 20) followed by a step back resets unload counter
    for (int i = 0; i < 19; ++i) {
        EXPECT_TRUE(detector.update(0.10) == smartscale::WeightStabilityDetector::State::kWaitingUnload);
    }
    EXPECT_TRUE(detector.update(5.00) == smartscale::WeightStabilityDetector::State::kWaitingUnload);

    // Full 20-sample unload (< 0.50 kg) returns detector to kIdle
    for (int i = 0; i < 19; ++i) {
        EXPECT_TRUE(detector.update(0.05) == smartscale::WeightStabilityDetector::State::kWaitingUnload);
    }
    EXPECT_TRUE(detector.update(0.05) == smartscale::WeightStabilityDetector::State::kIdle);
}

void test_face_embedder_utilities_and_pinouts() {
    // All built-in camera presets must avoid Octal PSRAM GPIO 26-37
    EXPECT_TRUE(smartscale::is_pinout_safe_for_octal_psram(smartscale::kPinoutFreenoveS3Wroom));
    EXPECT_TRUE(smartscale::is_pinout_safe_for_octal_psram(smartscale::kPinoutEsp32S3Eye));
    EXPECT_TRUE(smartscale::is_pinout_safe_for_octal_psram(smartscale::kPinoutXiaoS3Sense));
    EXPECT_TRUE(!smartscale::is_gpio_safe_for_octal_psram(26));
    EXPECT_TRUE(!smartscale::is_gpio_safe_for_octal_psram(35));
    EXPECT_TRUE(smartscale::is_gpio_safe_for_octal_psram(15));

    // L2 normalization produces unit norm
    std::array<float, smartscale::kEmbeddingDim> emb{};
    for (std::size_t i = 0; i < emb.size(); ++i) {
        emb[i] = static_cast<float>((i % 7) + 1);
    }
    EXPECT_TRUE(smartscale::l2_normalize_embedding(emb.data(), emb.size()));
    double norm_sq = 0.0;
    for (float v : emb) {
        norm_sq += static_cast<double>(v) * static_cast<double>(v);
    }
    EXPECT_NEAR(std::sqrt(norm_sq), 1.0, 1e-5);

    // Reject zero vector and NaN vector
    std::array<float, 4> zero_vec = {0.0f, 0.0f, 0.0f, 0.0f};
    EXPECT_TRUE(!smartscale::l2_normalize_embedding(zero_vec.data(), zero_vec.size()));
    std::array<float, 4> nan_vec = {1.0f, std::numeric_limits<float>::quiet_NaN(), 0.0f, 0.0f};
    EXPECT_TRUE(!smartscale::l2_normalize_embedding(nan_vec.data(), nan_vec.size()));
    EXPECT_TRUE(!smartscale::l2_normalize_embedding(nullptr, 4));

    // Primary face selection chooses largest qualifying box above score and min dimension
    std::vector<smartscale::FaceBoxCandidate> faces = {
        {0.95f, 10, 10, 40, 40},   // too small (30x30 < 48x48)
        {0.50f, 0, 0, 200, 200},   // score too low (< 0.60)
        {0.85f, 10, 10, 80, 80},   // 70x70 = 4900
        {0.78f, 20, 20, 130, 130}  // 110x110 = 12100 (primary)
    };
    EXPECT_TRUE(smartscale::select_primary_face(faces) == 3);
    EXPECT_TRUE(smartscale::select_primary_face({}) == -1);
}

}  // namespace

int main() {
    test_scale_calibration();
    test_median_moving_average_spike_rejection();
    test_stability_detector_and_unload_guard();
    test_face_embedder_utilities_and_pinouts();

    if (g_failures > 0) {
        std::cerr << g_failures << " assertion(s) failed\n";
        return EXIT_FAILURE;
    }
    std::cout << "test_scale_filter: ALL PASSED\n";
    return EXIT_SUCCESS;
}
