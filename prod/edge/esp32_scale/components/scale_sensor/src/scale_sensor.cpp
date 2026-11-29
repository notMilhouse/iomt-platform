#include "scale_sensor.hpp"

#ifdef ESP_PLATFORM

#include <cmath>
#include <cstring>

#include "driver/gpio.h"
#include "esp_log.h"
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "hx711.h"
#include "nvs.h"
#include "nvs_flash.h"

namespace smartscale {

namespace {

constexpr const char* kTag = "scale_sensor";
constexpr const char* kNvsKeyTare = "tare_offset";
constexpr const char* kNvsKeyFactor = "scale_factor";

hx711_t g_hx711_dev = {};

}  // namespace

bool ScaleSensor::init(const ScaleSensorConfig& cfg) noexcept {
    cfg_ = cfg;
    if (cfg_.nvs_namespace == nullptr || cfg_.nvs_namespace[0] == '\0') {
        cfg_.nvs_namespace = kDefaultNvsNamespace;
    }

    g_hx711_dev.dout = static_cast<gpio_num_t>(cfg_.dout_gpio);
    g_hx711_dev.pd_sck = static_cast<gpio_num_t>(cfg_.sck_gpio);
    g_hx711_dev.gain = HX711_GAIN_A_128;

    const esp_err_t err = hx711_init(&g_hx711_dev);
    if (err != ESP_OK) {
        ESP_LOGE(kTag, "hx711_init failed on DOUT=%d SCK=%d: %s",
                 cfg_.dout_gpio, cfg_.sck_gpio, esp_err_to_name(err));
        return false;
    }

    initialized_ = true;
    filter_.reset();

    if (load_calibration_from_nvs()) {
        ESP_LOGI(kTag, "Loaded calibration from NVS (%s): tare=%ld scale_factor=%.4f",
                 cfg_.nvs_namespace, static_cast<long>(calibration_.tare_offset),
                 calibration_.scale_factor);
    } else {
        ESP_LOGW(kTag, "No stored calibration in NVS (%s); run 'tare' and 'cal <kg>'",
                 cfg_.nvs_namespace);
    }

    return true;
}

bool ScaleSensor::read_raw(int32_t& out_raw) noexcept {
    if (!initialized_) {
        vTaskDelay(pdMS_TO_TICKS(100));
        return false;
    }

    const esp_err_t wait_err = hx711_wait(&g_hx711_dev, cfg_.read_timeout_ms);
    if (wait_err != ESP_OK) {
        ESP_LOGW(kTag, "HX711 not ready (%s); backing off 100 ms", esp_err_to_name(wait_err));
        vTaskDelay(pdMS_TO_TICKS(100));
        return false;
    }

    int32_t raw_value = 0;
    const esp_err_t read_err = hx711_read_data(&g_hx711_dev, &raw_value);
    if (read_err != ESP_OK) {
        ESP_LOGW(kTag, "HX711 read failed (%s); backing off 100 ms", esp_err_to_name(read_err));
        vTaskDelay(pdMS_TO_TICKS(100));
        return false;
    }

    out_raw = raw_value;
    return true;
}

bool ScaleSensor::read_filtered_kg(double& out_weight_kg) noexcept {
    int32_t raw = 0;
    if (!read_raw(raw)) {
        return false;
    }
    const double filtered = filter_.push(static_cast<double>(raw));
    out_weight_kg = calibration_.raw_to_kg(filtered);
    return true;
}

bool ScaleSensor::collect_average_raw(
    std::size_t sample_count,
    double& out_mean,
    double& out_stddev) noexcept {
    if (!initialized_ || sample_count == 0) {
        return false;
    }

    // Welford's online algorithm computes mean and variance without heap allocation.
    double mean = 0.0;
    double m2 = 0.0;
    std::size_t valid = 0;
    std::size_t attempts = 0;
    const std::size_t max_attempts = sample_count * 2;

    while (valid < sample_count && attempts < max_attempts) {
        ++attempts;
        int32_t raw = 0;
        if (!read_raw(raw)) {
            continue;
        }
        ++valid;
        const double x = static_cast<double>(raw);
        const double delta = x - mean;
        mean += delta / static_cast<double>(valid);
        const double delta2 = x - mean;
        m2 += delta * delta2;
        vTaskDelay(pdMS_TO_TICKS(100));
    }

    if (valid < sample_count) {
        ESP_LOGW(kTag, "Collected only %u/%u HX711 samples",
                 static_cast<unsigned>(valid), static_cast<unsigned>(sample_count));
        return false;
    }

    out_mean = mean;
    out_stddev = (valid > 1) ? std::sqrt(m2 / static_cast<double>(valid - 1)) : 0.0;
    return true;
}

bool ScaleSensor::run_startup_auto_tare(std::size_t sample_count) noexcept {
    double mean = 0.0;
    double stddev = 0.0;
    if (!collect_average_raw(sample_count, mean, stddev)) {
        ESP_LOGW(kTag, "Startup auto-tare aborted due to insufficient samples");
        return false;
    }

    if (stddev > cfg_.auto_tare_max_stddev) {
        ESP_LOGW(kTag, "Startup auto-tare skipped: stddev=%.2f exceeds threshold %.2f",
                 stddev, cfg_.auto_tare_max_stddev);
        return false;
    }

    calibration_.tare_offset = static_cast<int32_t>(std::llround(mean));
    filter_.reset();
    ESP_LOGI(kTag, "Startup auto-tare applied: tare_offset=%ld (stddev=%.2f)",
             static_cast<long>(calibration_.tare_offset), stddev);
    return true;
}

bool ScaleSensor::calibrate_zero(std::size_t sample_count) noexcept {
    ESP_LOGI(kTag, "Starting zero-load calibration (%u samples)...",
             static_cast<unsigned>(sample_count));
    double mean = 0.0;
    double stddev = 0.0;
    if (!collect_average_raw(sample_count, mean, stddev)) {
        ESP_LOGE(kTag, "Zero calibration failed: unable to sample HX711");
        return false;
    }

    calibration_.tare_offset = static_cast<int32_t>(std::llround(mean));
    filter_.reset();
    ESP_LOGI(kTag, "Zero calibration captured: tare_offset=%ld (stddev=%.2f)",
             static_cast<long>(calibration_.tare_offset), stddev);
    return save_calibration_to_nvs();
}

bool ScaleSensor::calibrate_span(double ref_weight_kg, std::size_t sample_count) noexcept {
    ESP_LOGI(kTag, "Starting span calibration with %.2f kg reference (%u samples)...",
             ref_weight_kg, static_cast<unsigned>(sample_count));
    double mean = 0.0;
    double stddev = 0.0;
    if (!collect_average_raw(sample_count, mean, stddev)) {
        ESP_LOGE(kTag, "Span calibration failed: unable to sample HX711");
        return false;
    }

    double new_factor = 0.0;
    if (!ScaleCalibration::compute_scale_factor(
            calibration_.tare_offset, mean, ref_weight_kg, new_factor)) {
        ESP_LOGE(kTag, "Span calibration rejected: invalid reference mass or insufficient ADC span");
        return false;
    }

    calibration_.scale_factor = new_factor;
    calibrated_ = true;
    filter_.reset();
    ESP_LOGI(kTag, "Span calibration captured: scale_factor=%.4f counts/kg (stddev=%.2f)",
             calibration_.scale_factor, stddev);
    return save_calibration_to_nvs();
}

bool ScaleSensor::load_calibration_from_nvs() noexcept {
    nvs_handle_t handle = 0;
    if (nvs_open(cfg_.nvs_namespace, NVS_READONLY, &handle) != ESP_OK) {
        return false;
    }

    int32_t tare = 0;
    double factor = 0.0;
    std::size_t factor_len = sizeof(factor);

    const esp_err_t err_tare = nvs_get_i32(handle, kNvsKeyTare, &tare);
    const esp_err_t err_factor = nvs_get_blob(handle, kNvsKeyFactor, &factor, &factor_len);
    nvs_close(handle);

    if (err_tare == ESP_OK) {
        calibration_.tare_offset = tare;
    }
    if (err_factor == ESP_OK && factor_len == sizeof(double) &&
        std::isfinite(factor) && std::abs(factor) >= ScaleCalibration::kMinScaleFactorAbs) {
        calibration_.scale_factor = factor;
        calibrated_ = (err_tare == ESP_OK);
        return calibrated_;
    }
    return false;
}

bool ScaleSensor::save_calibration_to_nvs() const noexcept {
    nvs_handle_t handle = 0;
    esp_err_t err = nvs_open(cfg_.nvs_namespace, NVS_READWRITE, &handle);
    if (err != ESP_OK) {
        ESP_LOGE(kTag, "nvs_open(%s) failed: %s", cfg_.nvs_namespace, esp_err_to_name(err));
        return false;
    }

    err = nvs_set_i32(handle, kNvsKeyTare, calibration_.tare_offset);
    if (err == ESP_OK) {
        err = nvs_set_blob(handle, kNvsKeyFactor, &calibration_.scale_factor, sizeof(double));
    }
    if (err == ESP_OK) {
        err = nvs_commit(handle);
    }
    nvs_close(handle);

    if (err != ESP_OK) {
        ESP_LOGE(kTag, "Failed to persist calibration to NVS: %s", esp_err_to_name(err));
        return false;
    }
    return true;
}

bool ScaleSensor::erase_calibration_in_nvs() noexcept {
    nvs_handle_t handle = 0;
    esp_err_t err = nvs_open(cfg_.nvs_namespace, NVS_READWRITE, &handle);
    if (err != ESP_OK) {
        return false;
    }
    err = nvs_erase_all(handle);
    if (err == ESP_OK) {
        err = nvs_commit(handle);
    }
    nvs_close(handle);

    calibration_ = ScaleCalibration{};
    calibrated_ = false;
    filter_.reset();
    return err == ESP_OK;
}

}  // namespace smartscale

#endif  // ESP_PLATFORM
