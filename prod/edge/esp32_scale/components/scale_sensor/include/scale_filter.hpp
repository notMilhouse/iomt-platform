#pragma once

#include <array>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace smartscale {

/// Linear two-point calibration parameters mapping filtered HX711 counts to kilograms.
struct ScaleCalibration {
    static constexpr double kMinSpanCounts = 100.0;
    static constexpr double kMinScaleFactorAbs = 1e-6;

    int32_t tare_offset = 0;
    double scale_factor = 1.0;

    /// Converts a filtered ADC reading to kilograms (clamped >= 0.0, rounded to 0.01 kg).
    double raw_to_kg(double filtered_raw) const noexcept;

    /// Computes linear scale factor (counts/kg) from zero offset and loaded reference reading.
    /// Returns false if ref_weight_kg <= 0, values are non-finite, or the ADC span is too small.
    static bool compute_scale_factor(
        int32_t tare_offset,
        double loaded_raw,
        double ref_weight_kg,
        double& out_scale_factor) noexcept;
};

/// Two-stage cascaded filter: 5-sample rolling median (spike rejection)
/// followed by a 5-sample moving average (noise smoothing).
class MedianMovingAverageFilter {
public:
    static constexpr std::size_t kMedianWindow = 5;
    static constexpr std::size_t kAverageWindow = 5;

    MedianMovingAverageFilter() noexcept = default;

    void reset() noexcept;

    /// Pushes one raw sample and returns the filtered output.
    double push(double raw_sample) noexcept;

    std::size_t sample_count() const noexcept { return total_samples_; }
    bool is_primed() const noexcept { return total_samples_ >= kMedianWindow; }

private:
    std::array<double, kMedianWindow> median_buf_{};
    std::size_t median_idx_ = 0;
    std::size_t median_count_ = 0;

    std::array<double, kAverageWindow> avg_buf_{};
    std::size_t avg_idx_ = 0;
    std::size_t avg_count_ = 0;

    std::size_t total_samples_ = 0;
};

/// Weight stability detector with configurable trigger threshold, stability window,
/// and unload reset guard preventing duplicate weigh-ins before stepping off.
class WeightStabilityDetector {
public:
    enum class State {
        kIdle,
        kMeasuring,
        kStabilized,
        kWaitingUnload
    };

    struct Config {
        double trigger_threshold_kg = 1.00;
        double stability_tolerance_kg = 0.05;
        std::size_t stability_window_samples = 10;
        double unload_threshold_kg = 0.50;
        std::size_t unload_window_samples = 20;  // 2.0 s at 10 Hz
    };

    WeightStabilityDetector() noexcept;
    explicit WeightStabilityDetector(const Config& cfg) noexcept;

    void reset() noexcept;

    /// Advances the stability detector with the latest filtered weight (kg).
    State update(double filtered_weight_kg) noexcept;

    /// Transitions from kStabilized into kWaitingUnload so the user must step off
    /// (< unload_threshold_kg for unload_window_samples) before a new weigh-in triggers.
    void acknowledge_session_complete() noexcept;

    State state() const noexcept { return state_; }
    double stabilized_weight_kg() const noexcept { return stabilized_weight_kg_; }
    const Config& config() const noexcept { return cfg_; }

private:
    void clear_stability_window() noexcept;
    bool is_window_stable(double& out_mean_kg) const noexcept;

    Config cfg_;
    State state_ = State::kIdle;
    std::vector<double> window_;
    std::size_t window_pos_ = 0;
    std::size_t window_count_ = 0;
    std::size_t unload_consecutive_count_ = 0;
    double stabilized_weight_kg_ = 0.0;
};

/// Rounds a weight in kilograms to 0.01 kg precision, clamping negative values to 0.0.
double clamp_and_round_kg(double kg) noexcept;

}  // namespace smartscale
