"""Data structures and typed exceptions for facial embedding extraction."""

from __future__ import annotations

from dataclasses import dataclass

import numpy as np


@dataclass(frozen=True, slots=True)
class ExtractionResult:
    """Validated, L2-normalized facial embedding extraction outcome."""

    embedding: np.ndarray
    dimension: int
    model_version: str
    detection_confidence: float
    face_bbox: tuple[int, int, int, int]
    processing_time_ms: int


class FaceExtractionError(Exception):
    """Base error for facial detection and embedding extraction failures."""

    default_code: str = "FACE_EXTRACTION_ERROR"

    def __init__(self, detail: str, *, code: str | None = None) -> None:
        self.code = code or self.default_code
        self.detail = detail
        super().__init__(detail)


class InvalidImageError(FaceExtractionError):
    """Raised when input image bytes or pixel arrays are corrupted, empty, or undersized."""

    default_code = "INVALID_IMAGE"


class NoFaceDetectedError(FaceExtractionError):
    """Raised when no qualifying face is found in the provided image."""

    default_code = "NO_FACE_DETECTED"


class MultipleFacesDetectedError(FaceExtractionError):
    """Raised in strict enrollment mode when more than one face is detected."""

    default_code = "MULTIPLE_FACES_DETECTED"


class LowQualityFaceError(FaceExtractionError):
    """Raised when the detected face fails confidence or minimum bounding box requirements."""

    default_code = "LOW_QUALITY_FACE"
