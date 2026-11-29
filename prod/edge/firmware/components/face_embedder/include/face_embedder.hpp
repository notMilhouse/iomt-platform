#pragma once

#include <array>
#include <cstddef>
#include <string>
#include <vector>

#include "camera_pins.hpp"

namespace smartscale {

inline constexpr std::size_t kEmbeddingDim = 512;
inline constexpr const char* kEspDlModelVersion = "espdl:mfn_s8:v1";
inline constexpr float kMinFaceScore = 0.60f;
inline constexpr int kMinFaceBoxPx = 48;

/// Portable detection candidate used to choose the primary face in a frame.
struct FaceBoxCandidate {
    float score = 0.0f;
    int x1 = 0;
    int y1 = 0;
    int x2 = 0;
    int y2 = 0;
};

/// Result of one on-device camera capture and biometric embedding extraction.
struct FaceEmbedResult {
    bool ok = false;
    bool face_detected = false;
    std::array<float, kEmbeddingDim> embedding{};
    std::string model_version = kEspDlModelVersion;
    float confidence = 0.0f;
    std::string error_reason;
};

/// L2-normalizes a float embedding vector in place using double-precision accumulation.
/// Returns false on null pointer, zero length, non-finite values, or near-zero norm.
bool l2_normalize_embedding(float* vec, std::size_t len) noexcept;

/// Selects the index of the largest face candidate meeting score >= min_score
/// and bounding box dimensions >= min_box_px x min_box_px.
/// Returns -1 when no candidate qualifies.
int select_primary_face(
    const std::vector<FaceBoxCandidate>& candidates,
    float min_score = kMinFaceScore,
    int min_box_px = kMinFaceBoxPx) noexcept;

/// On-device camera capture + esp-dl HumanFaceDetect + HumanFaceFeat pipeline.
/// Raw frames are kept strictly in PSRAM and returned to the camera driver before returning.
class FaceEmbedder {
public:
    FaceEmbedder() noexcept = default;
    ~FaceEmbedder() noexcept;

    FaceEmbedder(const FaceEmbedder&) = delete;
    FaceEmbedder& operator=(const FaceEmbedder&) = delete;

    /// Initializes the DVP camera in RGB565 QVGA PSRAM mode and loads esp-dl models.
    bool init(const CameraPinout& pinout = active_camera_pinout()) noexcept;

    /// Deinitializes camera and releases inference engines.
    void deinit() noexcept;

    /// Captures a fresh frame, detects the primary face, extracts a 512-d L2-normalized embedding,
    /// and immediately releases the frame buffer.
    FaceEmbedResult capture_and_extract() noexcept;

    bool is_initialized() const noexcept { return initialized_; }

private:
    bool initialized_ = false;
    void* detector_ = nullptr;
    void* feat_extractor_ = nullptr;
};

}  // namespace smartscale
