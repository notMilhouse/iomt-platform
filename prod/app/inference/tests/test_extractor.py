"""Unit and integration tests for face_core.FaceExtractor."""

from __future__ import annotations

import os
from dataclasses import dataclass
from typing import Any

import cv2
import numpy as np
import pytest

from face_core import (
    EMBEDDING_DIMENSION,
    MODEL_VERSION,
    FaceCoreConfig,
    FaceExtractionError,
    FaceExtractor,
    InvalidImageError,
    LowQualityFaceError,
    MultipleFacesDetectedError,
    NoFaceDetectedError,
)


@dataclass
class FakeFace:
    """Minimal stand-in matching InsightFace Face attributes."""

    bbox: np.ndarray
    det_score: float
    normed_embedding: np.ndarray | None = None
    embedding: np.ndarray | None = None


class FakeAnalyzer:
    """Deterministic analyzer double returning configured face detections."""

    def __init__(self, faces: list[FakeFace]) -> None:
        self._faces = faces

    def get(self, img: np.ndarray) -> list[Any]:
        return list(self._faces)


def _make_bgr_image(width: int = 320, height: int = 320) -> np.ndarray:
    return np.full((height, width, 3), 128, dtype=np.uint8)


def _encode_image(image_bgr: np.ndarray, ext: str = ".jpg") -> bytes:
    ok, encoded = cv2.imencode(ext, image_bgr)
    assert ok
    return encoded.tobytes()


def _unit_vector(seed: int, dim: int = EMBEDDING_DIMENSION) -> np.ndarray:
    rng = np.random.default_rng(seed)
    vec = rng.standard_normal(dim).astype(np.float32)
    return (vec / np.linalg.norm(vec)).astype(np.float32)


def _cosine_distance(a: np.ndarray, b: np.ndarray) -> float:
    return float(1.0 - np.dot(a, b) / (np.linalg.norm(a) * np.linalg.norm(b)))


class TestFaceExtractorEnrollmentMode:
    def test_valid_single_face_returns_unit_normalized_512d_embedding(self) -> None:
        raw_unnormalized = _unit_vector(42) * 7.5
        face = FakeFace(
            bbox=np.array([100.2, 80.7, 240.4, 250.6], dtype=np.float32),
            det_score=0.942,
            normed_embedding=raw_unnormalized,
        )
        extractor = FaceExtractor(analyzer=FakeAnalyzer([face]))

        result = extractor.extract_from_bgr(_make_bgr_image())

        assert result.dimension == EMBEDDING_DIMENSION
        assert result.embedding.shape == (EMBEDDING_DIMENSION,)
        assert result.embedding.dtype == np.float32
        assert abs(float(np.linalg.norm(result.embedding)) - 1.0) <= 1e-4
        assert result.model_version == MODEL_VERSION
        assert result.detection_confidence == pytest.approx(0.942, abs=1e-5)
        assert result.face_bbox == (100, 81, 240, 251)
        assert result.processing_time_ms >= 0

    def test_falls_back_to_raw_embedding_and_normalizes(self) -> None:
        raw_vec = _unit_vector(7) * 12.0
        face = FakeFace(
            bbox=np.array([50, 50, 180, 190], dtype=np.float32),
            det_score=0.88,
            normed_embedding=None,
            embedding=raw_vec,
        )
        extractor = FaceExtractor(analyzer=FakeAnalyzer([face]))

        result = extractor.extract_from_bgr(_make_bgr_image())

        assert result.embedding.shape == (EMBEDDING_DIMENSION,)
        assert abs(float(np.linalg.norm(result.embedding)) - 1.0) <= 1e-4

    def test_same_person_vs_different_person_cosine_distance(self) -> None:
        base_person_a = _unit_vector(100)
        rng = np.random.default_rng(101)
        perturbed_person_a = base_person_a + 0.05 * rng.standard_normal(EMBEDDING_DIMENSION).astype(
            np.float32
        )
        person_b = _unit_vector(200)

        ext_a1 = FaceExtractor(
            analyzer=FakeAnalyzer(
                [
                    FakeFace(
                        bbox=np.array([50, 50, 200, 220]),
                        det_score=0.95,
                        embedding=base_person_a,
                    )
                ]
            )
        )
        ext_a2 = FaceExtractor(
            analyzer=FakeAnalyzer(
                [
                    FakeFace(
                        bbox=np.array([52, 48, 205, 225]),
                        det_score=0.93,
                        embedding=perturbed_person_a,
                    )
                ]
            )
        )
        ext_b = FaceExtractor(
            analyzer=FakeAnalyzer(
                [FakeFace(bbox=np.array([40, 40, 210, 230]), det_score=0.96, embedding=person_b)]
            )
        )

        img = _make_bgr_image()
        res_a1 = ext_a1.extract_from_bgr(img)
        res_a2 = ext_a2.extract_from_bgr(img)
        res_b = ext_b.extract_from_bgr(img)

        assert _cosine_distance(res_a1.embedding, res_a2.embedding) < 0.45
        assert _cosine_distance(res_a1.embedding, res_b.embedding) > 0.55

    def test_no_face_raises_no_face_detected_error(self) -> None:
        extractor = FaceExtractor(analyzer=FakeAnalyzer([]))

        with pytest.raises(NoFaceDetectedError) as exc_info:
            extractor.extract_from_bgr(_make_bgr_image())

        assert exc_info.value.code == "NO_FACE_DETECTED"

    def test_multiple_faces_raises_multiple_faces_detected_error(self) -> None:
        faces = [
            FakeFace(
                bbox=np.array([20, 20, 120, 140]),
                det_score=0.95,
                normed_embedding=_unit_vector(1),
            ),
            FakeFace(
                bbox=np.array([150, 30, 260, 160]),
                det_score=0.92,
                normed_embedding=_unit_vector(2),
            ),
        ]
        extractor = FaceExtractor(analyzer=FakeAnalyzer(faces))

        with pytest.raises(MultipleFacesDetectedError) as exc_info:
            extractor.extract_from_bgr(_make_bgr_image())

        assert exc_info.value.code == "MULTIPLE_FACES_DETECTED"

    def test_low_detection_score_raises_low_quality_face_error(self) -> None:
        face = FakeFace(
            bbox=np.array([50, 50, 180, 200]),
            det_score=0.59,
            normed_embedding=_unit_vector(3),
        )
        extractor = FaceExtractor(analyzer=FakeAnalyzer([face]))

        with pytest.raises(LowQualityFaceError) as exc_info:
            extractor.extract_from_bgr(_make_bgr_image())

        assert exc_info.value.code == "LOW_QUALITY_FACE"

    def test_small_bbox_raises_face_too_small_error(self) -> None:
        face = FakeFace(
            bbox=np.array([100, 100, 155, 158]),  # 55x58 < 60x60
            det_score=0.95,
            normed_embedding=_unit_vector(4),
        )
        extractor = FaceExtractor(analyzer=FakeAnalyzer([face]))

        with pytest.raises(LowQualityFaceError) as exc_info:
            extractor.extract_from_bgr(_make_bgr_image())

        assert exc_info.value.code == "FACE_TOO_SMALL"


class TestFaceExtractorEdgeCaptureMode:
    def test_selects_largest_qualifying_face(self) -> None:
        small_face = FakeFace(
            bbox=np.array([10, 10, 80, 80]),  # 70x70 = 4900
            det_score=0.98,
            normed_embedding=_unit_vector(10),
        )
        largest_low_conf = FakeFace(
            bbox=np.array([0, 0, 250, 250]),  # low score, must be ignored
            det_score=0.40,
            normed_embedding=_unit_vector(11),
        )
        largest_valid = FakeFace(
            bbox=np.array([80, 60, 240, 240]),  # 160x180 = 28800
            det_score=0.91,
            normed_embedding=_unit_vector(12),
        )
        extractor = FaceExtractor(
            analyzer=FakeAnalyzer([small_face, largest_low_conf, largest_valid])
        )

        result = extractor.extract_from_bgr(_make_bgr_image(), allow_largest_face=True)

        assert result.face_bbox == (80, 60, 240, 240)
        assert np.allclose(result.embedding, _unit_vector(12), atol=1e-5)

    def test_no_qualifying_face_in_edge_mode_raises_no_face_detected(self) -> None:
        faces = [
            FakeFace(
                bbox=np.array([10, 10, 50, 50]),
                det_score=0.95,
                normed_embedding=_unit_vector(1),
            ),
            FakeFace(
                bbox=np.array([20, 20, 180, 180]),
                det_score=0.35,
                normed_embedding=_unit_vector(2),
            ),
        ]
        extractor = FaceExtractor(analyzer=FakeAnalyzer(faces))

        with pytest.raises(NoFaceDetectedError):
            extractor.extract_from_bgr(_make_bgr_image(), allow_largest_face=True)


class TestFaceExtractorValidation:
    def test_empty_bytes_raises_invalid_image(self) -> None:
        extractor = FaceExtractor(analyzer=FakeAnalyzer([]))
        with pytest.raises(InvalidImageError):
            extractor.extract_from_bytes(b"")

    def test_corrupted_bytes_raises_invalid_image(self) -> None:
        extractor = FaceExtractor(analyzer=FakeAnalyzer([]))
        with pytest.raises(InvalidImageError):
            extractor.extract_from_bytes(b"\xff\xd8\xffcorrupted-payload")

    def test_undersized_image_raises_invalid_image(self) -> None:
        extractor = FaceExtractor(analyzer=FakeAnalyzer([]))
        tiny = _make_bgr_image(width=120, height=120)
        with pytest.raises(InvalidImageError):
            extractor.extract_from_bgr(tiny)

    def test_non_3_channel_image_raises_invalid_image(self) -> None:
        extractor = FaceExtractor(analyzer=FakeAnalyzer([]))
        grayscale = np.zeros((200, 200), dtype=np.uint8)
        with pytest.raises(InvalidImageError):
            extractor.extract_from_bgr(grayscale)

    def test_extract_from_bytes_decodes_in_memory(self) -> None:
        face = FakeFace(
            bbox=np.array([60, 60, 200, 220]),
            det_score=0.92,
            normed_embedding=_unit_vector(99),
        )
        extractor = FaceExtractor(analyzer=FakeAnalyzer([face]))
        raw_jpeg = _encode_image(_make_bgr_image(), ".jpg")

        result = extractor.extract_from_bytes(raw_jpeg)

        assert result.dimension == EMBEDDING_DIMENSION
        assert abs(float(np.linalg.norm(result.embedding)) - 1.0) <= 1e-4

    def test_wrong_embedding_dimension_raises_error(self) -> None:
        face = FakeFace(
            bbox=np.array([60, 60, 200, 220]),
            det_score=0.95,
            normed_embedding=np.ones(128, dtype=np.float32),
        )
        extractor = FaceExtractor(analyzer=FakeAnalyzer([face]))

        with pytest.raises(FaceExtractionError) as exc_info:
            extractor.extract_from_bgr(_make_bgr_image())

        assert exc_info.value.code == "INVALID_EMBEDDING_DIMENSION"

    def test_non_finite_embedding_raises_error(self) -> None:
        vec = _unit_vector(5)
        vec[0] = np.nan
        face = FakeFace(bbox=np.array([60, 60, 200, 220]), det_score=0.95, normed_embedding=vec)
        extractor = FaceExtractor(analyzer=FakeAnalyzer([face]))

        with pytest.raises(FaceExtractionError) as exc_info:
            extractor.extract_from_bgr(_make_bgr_image())

        assert exc_info.value.code == "INVALID_EMBEDDING_VALUES"

    def test_zero_norm_embedding_raises_error(self) -> None:
        face = FakeFace(
            bbox=np.array([60, 60, 200, 220]),
            det_score=0.95,
            normed_embedding=np.zeros(EMBEDDING_DIMENSION, dtype=np.float32),
        )
        extractor = FaceExtractor(analyzer=FakeAnalyzer([face]))

        with pytest.raises(FaceExtractionError) as exc_info:
            extractor.extract_from_bgr(_make_bgr_image())

        assert exc_info.value.code == "INVALID_EMBEDDING_NORM"


@pytest.mark.integration
@pytest.mark.skipif(
    os.environ.get("RUN_REAL_MODEL_TESTS") != "1",
    reason="Set RUN_REAL_MODEL_TESTS=1 to run tests against the real InsightFace buffalo_s model.",
)
def test_real_buffalo_s_blank_image_raises_no_face() -> None:
    extractor = FaceExtractor(config=FaceCoreConfig())
    blank = _make_bgr_image(width=640, height=640)

    with pytest.raises(NoFaceDetectedError):
        extractor.extract_from_bgr(blank)
