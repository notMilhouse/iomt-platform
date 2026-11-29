#include "face_embedder.hpp"

#include <cmath>
#include <cstdint>
#include <cstring>

#ifdef ESP_PLATFORM
#include "dl_image_define.hpp"
#include "esp_camera.h"
#include "esp_log.h"
#include "human_face_detect.hpp"
#include "human_face_feat.hpp"
#endif

namespace smartscale {

bool l2_normalize_embedding(float* vec, std::size_t len) noexcept {
    if (vec == nullptr || len == 0) {
        return false;
    }

    double sum_sq = 0.0;
    for (std::size_t i = 0; i < len; ++i) {
        if (!std::isfinite(vec[i])) {
            return false;
        }
        const double v = static_cast<double>(vec[i]);
        sum_sq += v * v;
    }

    constexpr double kMinNormSq = 1e-24;
    if (!std::isfinite(sum_sq) || sum_sq < kMinNormSq) {
        return false;
    }

    const double inv_norm = 1.0 / std::sqrt(sum_sq);
    for (std::size_t i = 0; i < len; ++i) {
        vec[i] = static_cast<float>(static_cast<double>(vec[i]) * inv_norm);
    }
    return true;
}

int select_primary_face(
    const std::vector<FaceBoxCandidate>& candidates,
    float min_score,
    int min_box_px) noexcept {
    int best_idx = -1;
    int64_t best_area = -1;

    for (std::size_t i = 0; i < candidates.size(); ++i) {
        const auto& c = candidates[i];
        if (!std::isfinite(c.score) || c.score < min_score) {
            continue;
        }
        const int width = c.x2 - c.x1;
        const int height = c.y2 - c.y1;
        if (width < min_box_px || height < min_box_px) {
            continue;
        }
        const int64_t area = static_cast<int64_t>(width) * static_cast<int64_t>(height);
        if (area > best_area) {
            best_area = area;
            best_idx = static_cast<int>(i);
        }
    }

    return best_idx;
}

#ifdef ESP_PLATFORM

namespace {

constexpr const char* kTag = "face_embedder";

/// RAII guard ensuring esp_camera_fb_return() is invoked on every return path.
class CameraFrameGuard {
public:
    explicit CameraFrameGuard(camera_fb_t* fb) noexcept : fb_(fb) {}
    ~CameraFrameGuard() noexcept { release(); }

    CameraFrameGuard(const CameraFrameGuard&) = delete;
    CameraFrameGuard& operator=(const CameraFrameGuard&) = delete;

    camera_fb_t* get() const noexcept { return fb_; }

    void release() noexcept {
        if (fb_ != nullptr) {
            esp_camera_fb_return(fb_);
            fb_ = nullptr;
        }
    }

private:
    camera_fb_t* fb_ = nullptr;
};

}  // namespace

FaceEmbedder::~FaceEmbedder() noexcept {
    deinit();
}

bool FaceEmbedder::init(const CameraPinout& pinout) noexcept {
    if (initialized_) {
        return true;
    }

    camera_config_t config = {};
    config.pin_pwdn = pinout.pwdn;
    config.pin_reset = pinout.reset;
    config.pin_xclk = pinout.xclk;
    config.pin_sccb_sda = pinout.siod;
    config.pin_sccb_scl = pinout.sioc;

    config.pin_d7 = pinout.y9;
    config.pin_d6 = pinout.y8;
    config.pin_d5 = pinout.y7;
    config.pin_d4 = pinout.y6;
    config.pin_d3 = pinout.y5;
    config.pin_d2 = pinout.y4;
    config.pin_d1 = pinout.y3;
    config.pin_d0 = pinout.y2;
    config.pin_vsync = pinout.vsync;
    config.pin_href = pinout.href;
    config.pin_pclk = pinout.pclk;

    config.xclk_freq_hz = 20000000;
    config.ledc_timer = LEDC_TIMER_0;
    config.ledc_channel = LEDC_CHANNEL_0;
    config.pixel_format = PIXFORMAT_RGB565;
    config.frame_size = FRAMESIZE_QVGA;
    config.fb_count = 2;
    config.fb_location = CAMERA_FB_IN_PSRAM;
    config.grab_mode = CAMERA_GRAB_LATEST;

    const esp_err_t err = esp_camera_init(&config);
    if (err != ESP_OK) {
        ESP_LOGE(kTag, "esp_camera_init failed for board '%s': %s",
                 pinout.board_name, esp_err_to_name(err));
        return false;
    }

    auto* detect = new (std::nothrow) HumanFaceDetect();
    auto* feat = new (std::nothrow) HumanFaceFeat();
    if (detect == nullptr || feat == nullptr) {
        ESP_LOGE(kTag, "Failed to allocate esp-dl face detection/recognition models");
        delete detect;
        delete feat;
        esp_camera_deinit();
        return false;
    }

    detector_ = detect;
    feat_extractor_ = feat;
    initialized_ = true;
    ESP_LOGI(kTag, "Camera (%s, QVGA RGB565 PSRAM) and esp-dl (%s) ready",
             pinout.board_name, kEspDlModelVersion);
    return true;
}

void FaceEmbedder::deinit() noexcept {
    if (detector_ != nullptr) {
        delete static_cast<HumanFaceDetect*>(detector_);
        detector_ = nullptr;
    }
    if (feat_extractor_ != nullptr) {
        delete static_cast<HumanFaceFeat*>(feat_extractor_);
        feat_extractor_ = nullptr;
    }
    if (initialized_) {
        esp_camera_deinit();
        initialized_ = false;
    }
}

FaceEmbedResult FaceEmbedder::capture_and_extract() noexcept {
    FaceEmbedResult result;
    result.model_version = kEspDlModelVersion;

    if (!initialized_ || detector_ == nullptr || feat_extractor_ == nullptr) {
        result.error_reason = "EMBEDDER_NOT_INITIALIZED";
        return result;
    }

    CameraFrameGuard frame(esp_camera_fb_get());
    camera_fb_t* fb = frame.get();
    if (fb == nullptr || fb->buf == nullptr || fb->len == 0) {
        ESP_LOGE(kTag, "esp_camera_fb_get returned null or empty buffer");
        result.error_reason = "CAMERA_CAPTURE_FAILED";
        return result;
    }

    dl::image::img_t img = {};
    img.data = fb->buf;
    img.width = static_cast<uint16_t>(fb->width);
    img.height = static_cast<uint16_t>(fb->height);
    img.pix_type = dl::image::DL_IMAGE_PIX_TYPE_RGB565;

    auto* detect = static_cast<HumanFaceDetect*>(detector_);
    auto* feat = static_cast<HumanFaceFeat*>(feat_extractor_);

    auto& detections = detect->run(img);
    if (detections.empty()) {
        result.error_reason = "NO_FACE_DETECTED";
        return result;
    }

    std::vector<FaceBoxCandidate> candidates;
    candidates.reserve(detections.size());
    std::vector<const dl::detect::result_t*> raw_ptrs;
    raw_ptrs.reserve(detections.size());

    for (const auto& det : detections) {
        if (det.box.size() < 4 || det.keypoint.size() < 10) {
            continue;
        }
        candidates.push_back(FaceBoxCandidate{
            .score = det.score,
            .x1 = det.box[0],
            .y1 = det.box[1],
            .x2 = det.box[2],
            .y2 = det.box[3],
        });
        raw_ptrs.push_back(&det);
    }

    const int best_idx = select_primary_face(candidates, kMinFaceScore, kMinFaceBoxPx);
    if (best_idx < 0) {
        result.error_reason = "NO_QUALIFYING_FACE";
        return result;
    }

    const dl::detect::result_t* primary = raw_ptrs[static_cast<std::size_t>(best_idx)];
    result.face_detected = true;
    result.confidence = primary->score;

    dl::TensorBase* feat_tensor = feat->run(img, primary->keypoint);
    // Immediately return the PSRAM frame buffer once inference completes.
    frame.release();

    if (feat_tensor == nullptr || feat_tensor->size != static_cast<int>(kEmbeddingDim)) {
        ESP_LOGE(kTag, "Unexpected esp-dl feature tensor output");
        result.error_reason = "EMBEDDING_EXTRACTION_FAILED";
        return result;
    }

    if (feat_tensor->dtype == dl::DATA_TYPE_FLOAT) {
        const auto* src = static_cast<const float*>(feat_tensor->data);
        std::memcpy(result.embedding.data(), src, kEmbeddingDim * sizeof(float));
    } else if (feat_tensor->dtype == dl::DATA_TYPE_INT8) {
        const auto* src = static_cast<const int8_t*>(feat_tensor->data);
        const float scale = DL_SCALE(feat_tensor->exponent);
        for (std::size_t i = 0; i < kEmbeddingDim; ++i) {
            result.embedding[i] = static_cast<float>(src[i]) * scale;
        }
    } else if (feat_tensor->dtype == dl::DATA_TYPE_INT16) {
        const auto* src = static_cast<const int16_t*>(feat_tensor->data);
        const float scale = DL_SCALE(feat_tensor->exponent);
        for (std::size_t i = 0; i < kEmbeddingDim; ++i) {
            result.embedding[i] = static_cast<float>(src[i]) * scale;
        }
    } else {
        result.error_reason = "UNSUPPORTED_TENSOR_DTYPE";
        return result;
    }

    if (!l2_normalize_embedding(result.embedding.data(), kEmbeddingDim)) {
        result.error_reason = "ZERO_NORM_EMBEDDING";
        return result;
    }

    result.ok = true;
    return result;
}

#else

FaceEmbedder::~FaceEmbedder() noexcept = default;

bool FaceEmbedder::init(const CameraPinout&) noexcept {
    initialized_ = false;
    return false;
}

void FaceEmbedder::deinit() noexcept {
    initialized_ = false;
}

FaceEmbedResult FaceEmbedder::capture_and_extract() noexcept {
    FaceEmbedResult result;
    result.error_reason = "NOT_SUPPORTED_ON_HOST";
    return result;
}

#endif  // ESP_PLATFORM

}  // namespace smartscale
