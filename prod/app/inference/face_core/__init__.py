"""Shared facial biometric extraction core package."""

from face_core.config import (
    DEFAULT_DET_SIZE,
    DEFAULT_MAX_IMAGE_BYTES,
    DEFAULT_PROVIDER,
    EMBEDDING_DIMENSION,
    MIN_DETECTION_SCORE,
    MIN_FACE_SIZE_PX,
    MIN_IMAGE_SIZE_PX,
    MODEL_PACK,
    MODEL_VERSION,
    FaceCoreConfig,
)
from face_core.extractor import FaceExtractor
from face_core.models import (
    ExtractionResult,
    FaceExtractionError,
    InvalidImageError,
    LowQualityFaceError,
    MultipleFacesDetectedError,
    NoFaceDetectedError,
)

__all__ = [
    "DEFAULT_DET_SIZE",
    "DEFAULT_MAX_IMAGE_BYTES",
    "DEFAULT_PROVIDER",
    "EMBEDDING_DIMENSION",
    "MIN_DETECTION_SCORE",
    "MIN_FACE_SIZE_PX",
    "MIN_IMAGE_SIZE_PX",
    "MODEL_PACK",
    "MODEL_VERSION",
    "ExtractionResult",
    "FaceCoreConfig",
    "FaceExtractionError",
    "FaceExtractor",
    "InvalidImageError",
    "LowQualityFaceError",
    "MultipleFacesDetectedError",
    "NoFaceDetectedError",
]
