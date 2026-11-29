#include "scale_filter.hpp"

#include <algorithm>
#include <cmath>
#include <limits>

namespace smartscale {

double clamp_and_round_kg(double kg) noexcept {
    if (!std::isfinite(kg) || kg <= 0.0) {
        return 0.0;
    }
    const double rounded = std::round(kg * 100.0) / 100.0;
    return (rounded <= 0.0) ? 0.0 : rounded;
}

double ScaleCalibration::raw_to_kg(double filtered_raw) const noexcept {
    if (!std::isfinite(filtered_raw) || !std::isfinite(scale_factor)) {
        return 0.0;
    }
    if (std::abs(scale_factor) < kMinScaleFactorAbs) {
        return 0.0;
    }
    const double kg = (filtered_raw - static_cast<double>(tare_offset)) / scale_factor;
    return clamp_and_round_kg(kg);
}

bool ScaleCalibration::compute_scale_factor(
    int32_t tare_offset,
    double loaded_raw,
    double ref_weight_kg,
    double& out_scale_factor) noexcept {
    if (!std::isfinite(loaded_raw) || !std::isfinite(ref_weight_kg) || ref_weight_kg <= 0.0) {
        return false;
    }
    const double span = loaded_raw - static_cast<double>(tare_offset);
    if (!std::isfinite(span) || std::abs(span) < kMinSpanCounts) {
        return false;
    }
    const double factor = span / ref_weight_kg;
    if (!std::isfinite(factor) || std::abs(factor) < kMinScaleFactorAbs) {
        return false;
    }
    out_scale_factor = factor;
    return true;
}

void MedianMovingAverageFilter::reset() noexcept {
    median_buf_.fill(0.0);
    median_idx_ = 0;
    median_count_ = 0;

    avg_buf_.fill(0.0);
    avg_idx_ = 0;
    avg_count_ = 0;

    total_samples_ = 0;
}

double MedianMovingAverageFilter::push(double raw_sample) noexcept {
    if (!std::isfinite(raw_sample)) {
        raw_sample = 0.0;
    }

    median_buf_[median_idx_] = raw_sample;
    median_idx_ = (median_idx_ + 1) % kMedianWindow;
    if (median_count_ < kMedianWindow) {
        ++median_count_;
    }

    std::array<double, kMedianWindow> sorted{};
    for (std::size_t i = 0; i < median_count_; ++i) {
        sorted[i] = median_buf_[i];
    }
    std::sort(sorted.begin(), sorted.begin() + static_cast<std::ptrdiff_t>(median_count_));

    double median_val = 0.0;
    if ((median_count_ % 2) == 1) {
        median_val = sorted[median_count_ / 2];
    } else {
        median_val = 0.5 * (sorted[(median_count_ / 2) - 1] + sorted[median_count_ / 2]);
    }

    avg_buf_[avg_idx_] = median_val;
    avg_idx_ = (avg_idx_ + 1) % kAverageWindow;
    if (avg_count_ < kAverageWindow) {
        ++avg_count_;
    }

    double sum = 0.0;
    for (std::size_t i = 0; i < avg_count_; ++i) {
        sum += avg_buf_[i];
    }

    ++total_samples_;
    return sum / static_cast<double>(avg_count_);
}

WeightStabilityDetector::WeightStabilityDetector() noexcept
    : WeightStabilityDetector(Config{}) {}

WeightStabilityDetector::WeightStabilityDetector(const Config& cfg) noexcept
    : cfg_(cfg) {
    if (cfg_.stability_window_samples == 0) {
        cfg_.stability_window_samples = 1;
    }
    if (cfg_.unload_window_samples == 0) {
        cfg_.unload_window_samples = 1;
    }
    window_.assign(cfg_.stability_window_samples, 0.0);
}

void WeightStabilityDetector::reset() noexcept {
    state_ = State::kIdle;
    clear_stability_window();
    unload_consecutive_count_ = 0;
    stabilized_weight_kg_ = 0.0;
}

void WeightStabilityDetector::clear_stability_window() noexcept {
    window_pos_ = 0;
    window_count_ = 0;
}

bool WeightStabilityDetector::is_window_stable(double& out_mean_kg) const noexcept {
    if (window_count_ < cfg_.stability_window_samples) {
        return false;
    }

    double min_val = std::numeric_limits<double>::infinity();
    double max_val = -std::numeric_limits<double>::infinity();
    double sum = 0.0;
    for (std::size_t i = 0; i < cfg_.stability_window_samples; ++i) {
        const double v = window_[i];
        if (v < min_val) {
            min_val = v;
        }
        if (v > max_val) {
            max_val = v;
        }
        sum += v;
    }

    // Small epsilon guards binary floating-point subtraction at the exact boundary (e.g., 70.05 - 70.00).
    constexpr double kEps = 1e-9;
    if ((max_val - min_val) <= (cfg_.stability_tolerance_kg + kEps)) {
        out_mean_kg = clamp_and_round_kg(sum / static_cast<double>(cfg_.stability_window_samples));
        return true;
    }
    return false;
}

WeightStabilityDetector::State WeightStabilityDetector::update(double filtered_weight_kg) noexcept {
    const double weight = clamp_and_round_kg(filtered_weight_kg);

    switch (state_) {
        case State::kIdle: {
            if (weight > cfg_.trigger_threshold_kg) {
                state_ = State::kMeasuring;
                unload_consecutive_count_ = 0;
                clear_stability_window();
                window_[window_pos_] = weight;
                window_pos_ = (window_pos_ + 1) % cfg_.stability_window_samples;
                window_count_ = 1;
                double mean_kg = 0.0;
                if (is_window_stable(mean_kg)) {
                    stabilized_weight_kg_ = mean_kg;
                    state_ = State::kStabilized;
                }
            }
            break;
        }

        case State::kMeasuring: {
            if (weight < cfg_.unload_threshold_kg) {
                clear_stability_window();
                ++unload_consecutive_count_;
                if (unload_consecutive_count_ >= cfg_.unload_window_samples) {
                    unload_consecutive_count_ = 0;
                    state_ = State::kIdle;
                }
                break;
            }

            unload_consecutive_count_ = 0;
            if (weight <= cfg_.trigger_threshold_kg) {
                clear_stability_window();
                break;
            }

            window_[window_pos_] = weight;
            window_pos_ = (window_pos_ + 1) % cfg_.stability_window_samples;
            if (window_count_ < cfg_.stability_window_samples) {
                ++window_count_;
            }

            double mean_kg = 0.0;
            if (is_window_stable(mean_kg)) {
                stabilized_weight_kg_ = mean_kg;
                state_ = State::kStabilized;
            }
            break;
        }

        case State::kStabilized: {
            // Stay in kStabilized until the caller invokes acknowledge_session_complete().
            break;
        }

        case State::kWaitingUnload: {
            if (weight < cfg_.unload_threshold_kg) {
                ++unload_consecutive_count_;
                if (unload_consecutive_count_ >= cfg_.unload_window_samples) {
                    unload_consecutive_count_ = 0;
                    clear_stability_window();
                    stabilized_weight_kg_ = 0.0;
                    state_ = State::kIdle;
                }
            } else {
                unload_consecutive_count_ = 0;
            }
            break;
        }
    }

    return state_;
}

void WeightStabilityDetector::acknowledge_session_complete() noexcept {
    if (state_ == State::kStabilized || state_ == State::kMeasuring) {
        state_ = State::kWaitingUnload;
        clear_stability_window();
        unload_consecutive_count_ = 0;
    }
}

}  // namespace smartscale
