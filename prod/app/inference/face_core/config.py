"""Model version constants and runtime configuration for face_core."""

from __future__ import annotations

import os
from dataclasses import dataclass, field
from pathlib import Path

MODEL_PACK: str = "buffalo_s"
MODEL_VERSION: str = "buffalo_s:w600k_mbf:v1"
EMBEDDING_DIMENSION: int = 512
MIN_DETECTION_SCORE: float = 0.60
MIN_FACE_SIZE_PX: int = 60
MIN_IMAGE_SIZE_PX: int = 160
DEFAULT_DET_SIZE: tuple[int, int] = (640, 640)
DEFAULT_PROVIDER: str = "CPUExecutionProvider"
DEFAULT_MAX_IMAGE_BYTES: int = 10 * 1024 * 1024  # 10 MB


def default_models_root() -> str:
    """Resolve the InsightFace model cache directory from INSIGHTFACE_HOME or user home."""
    return os.environ.get("INSIGHTFACE_HOME", str(Path.home() / ".insightface"))


@dataclass(frozen=True, slots=True)
class FaceCoreConfig:
    """Immutable configuration controlling face detection and embedding extraction."""

    model_pack: str = MODEL_PACK
    model_version: str = MODEL_VERSION
    embedding_dimension: int = EMBEDDING_DIMENSION
    min_detection_score: float = MIN_DETECTION_SCORE
    min_face_size_px: int = MIN_FACE_SIZE_PX
    min_image_size_px: int = MIN_IMAGE_SIZE_PX
    det_size: tuple[int, int] = DEFAULT_DET_SIZE
    providers: tuple[str, ...] = (DEFAULT_PROVIDER,)
    models_root: str = field(default_factory=default_models_root)
