#pragma once

#include "scale_filter.hpp"

#include <cstddef>
#include <cstdint>

namespace smartscale {

struct ScaleSensorConfig {
    int dout_gpio = 1;
    int sck_gpio = 2;
    const char* nvs_namespace = "scale_cal";
    uint32_t read_timeout_ms = 500;
    double auto_tare_max_stddev = 1500.0;
};

/// Hardware and NVS adapter wrapping the HX711 24-bit ADC and portable scale filter.
class ScaleSensor {
public:
    static constexpr const char* kDefaultNvsNamespace = "scale_cal";
    static constexpr std::size_t kAutoTareSamples = 20;
    static constexpr std::size_t kCalibrationSamples = 30;

    ScaleSensor() noexcept = default;
    ~ScaleSensor() noexcept = default;

    /// Initializes HX711 GPIO bus (Channel A, Gain 128) and loads calibration from NVS.
    bool init(const ScaleSensorConfig& cfg) noexcept;

    /// Reads one raw 24-bit signed sample from HX711.
    /// Uses non-spinning backoff on timeout/read errors.
    bool read_raw(int32_t& out_raw) noexcept;

    /// Samples raw ADC, passes through median + moving average filter, converts to kg.
    bool read_filtered_kg(double& out_weight_kg) noexcept;

    /// Collects 20 samples over ~2 s at boot; updates runtime tare_offset if noise is below threshold.
    bool run_startup_auto_tare(std::size_t sample_count = kAutoTareSamples) noexcept;

    /// Step 1 of 2-point calibration: averages empty-scale samples and commits tare_offset to NVS.
    bool calibrate_zero(std::size_t sample_count = kCalibrationSamples) noexcept;

    /// Step 2 of 2-point calibration: averages loaded samples for ref_weight_kg and commits scale_factor to NVS.
    bool calibrate_span(double ref_weight_kg, std::size_t sample_count = kCalibrationSamples) noexcept;

    /// Loads/saves linear calibration parameters from/to NVS namespace "scale_cal".
    bool load_calibration_from_nvs() noexcept;
    bool save_calibration_to_nvs() const noexcept;

    void reset_filter() noexcept { filter_.reset(); }

    const ScaleCalibration& calibration() const noexcept { return calibration_; }
    void set_calibration(const ScaleCalibration& cal) noexcept { calibration_ = cal; }
    bool is_calibrated() const noexcept { return calibrated_; }

private:
    bool collect_average_raw(std::size_t sample_count, double& out_mean, double& out_stddev) noexcept;

    ScaleSensorConfig cfg_{};
    ScaleCalibration calibration_{};
    MedianMovingAverageFilter filter_{};
    bool initialized_ = false;
    bool calibrated_ = false;
};

}  // namespace smartscale
