"""In-memory face detection, 5-point alignment, and 512-d embedding extraction."""

from __future__ import annotations

import logging
import math
import time
from typing import Any, Protocol

import cv2
import numpy as np

from face_core.config import FaceCoreConfig
from face_core.models import (
    ExtractionResult,
    FaceExtractionError,
    InvalidImageError,
    LowQualityFaceError,
    MultipleFacesDetectedError,
    NoFaceDetectedError,
)

logger = logging.getLogger(__name__)


class FaceAnalyzerProtocol(Protocol):
    """Minimal protocol satisfied by InsightFace FaceAnalysis and test doubles."""

    def get(self, img: np.ndarray) -> list[Any]:
        """Detect faces and compute embeddings on a BGR image."""
        ...


class FaceExtractor:
    """Extracts L2-normalized 512-dimensional face embeddings strictly in memory.

    Uses InsightFace ``buffalo_s`` (SCRFD ``det_500m`` + 5-point similarity alignment +
    MobileFaceNet ``w600k_mbf``) so dashboard enrollment and edge clients share the exact
    same embedding vector space.
    """

    def __init__(
        self,
        config: FaceCoreConfig | None = None,
        *,
        analyzer: FaceAnalyzerProtocol | None = None,
    ) -> None:
        self._config = config or FaceCoreConfig()
        self._analyzer: FaceAnalyzerProtocol = (
            analyzer if analyzer is not None else self._build_analyzer(self._config)
        )

    @property
    def config(self) -> FaceCoreConfig:
        """Return the immutable extractor configuration."""
        return self._config

    @property
    def provider(self) -> str:
        """Return the primary ONNX Runtime execution provider."""
        return self._config.providers[0] if self._config.providers else "CPUExecutionProvider"

    @staticmethod
    def _build_analyzer(config: FaceCoreConfig) -> FaceAnalyzerProtocol:
        """Initialize InsightFace FaceAnalysis with detection and recognition modules."""
        from insightface.app import FaceAnalysis

        logger.info(
            "Loading InsightFace model pack '%s' (version=%s, root=%s, providers=%s)",
            config.model_pack,
            config.model_version,
            config.models_root,
            list(config.providers),
        )
        analyzer = FaceAnalysis(
            name=config.model_pack,
            root=config.models_root,
            providers=list(config.providers),
            allowed_modules=["detection", "recognition"],
        )
        analyzer.prepare(ctx_id=-1, det_size=config.det_size)
        return analyzer

    def extract_from_bytes(
        self,
        image_bytes: bytes,
        *,
        allow_largest_face: bool = False,
    ) -> ExtractionResult:
        """Decode image bytes strictly in memory and extract a validated face embedding."""
        if not image_bytes:
            raise InvalidImageError("Image payload is empty.")

        buffer = np.frombuffer(image_bytes, dtype=np.uint8)
        image_bgr = cv2.imdecode(buffer, cv2.IMREAD_COLOR)
        if image_bgr is None:
            raise InvalidImageError("Unable to decode image bytes as a valid color image.")

        return self.extract_from_bgr(image_bgr, allow_largest_face=allow_largest_face)

    def extract_from_bgr(
        self,
        image_bgr: np.ndarray,
        *,
        allow_largest_face: bool = False,
    ) -> ExtractionResult:
        """Validate a BGR image and extract a single L2-normalized 512-d face embedding.

        Args:
            image_bgr: Decoded OpenCV BGR image array of shape ``(H, W, 3)``.
            allow_largest_face: When ``False`` (enrollment mode), rejects images with more
                than one detected face. When ``True`` (edge capture mode), selects the
                largest face meeting minimum confidence and size requirements.
        """
        started = time.perf_counter()
        self._validate_image(image_bgr)

        faces = self._analyzer.get(image_bgr)
        selected_face = self._select_face(faces, allow_largest_face=allow_largest_face)

        embedding = self._extract_normalized_embedding(selected_face)
        bbox = self._parse_bbox(selected_face.bbox)
        confidence = float(selected_face.det_score)
        elapsed_ms = max(0, int(round((time.perf_counter() - started) * 1000)))

        return ExtractionResult(
            embedding=embedding,
            dimension=self._config.embedding_dimension,
            model_version=self._config.model_version,
            detection_confidence=round(confidence, 6),
            face_bbox=bbox,
            processing_time_ms=elapsed_ms,
        )

    def _validate_image(self, image_bgr: np.ndarray) -> None:
        if not isinstance(image_bgr, np.ndarray) or image_bgr.size == 0:
            raise InvalidImageError("Decoded image is empty.")

        if image_bgr.ndim != 3 or image_bgr.shape[2] != 3:
            raise InvalidImageError(
                f"Expected a 3-channel BGR image, got shape {getattr(image_bgr, 'shape', None)}."
            )

        height, width = image_bgr.shape[:2]
        min_dim = self._config.min_image_size_px
        if height < min_dim or width < min_dim:
            raise InvalidImageError(
                f"Image resolution {width}x{height} is below minimum required {min_dim}x{min_dim}."
            )

    def _select_face(self, faces: list[Any], *, allow_largest_face: bool) -> Any:
        if not faces:
            raise NoFaceDetectedError(
                "No face with sufficient confidence was detected in the image."
            )

        if not allow_largest_face:
            if len(faces) > 1:
                raise MultipleFacesDetectedError(
                    f"Expected exactly one face for enrollment, but detected {len(faces)} faces."
                )
            face = faces[0]
            self._validate_face_quality(face)
            return face

        qualifying: list[tuple[int, Any]] = []
        for face in faces:
            score = float(getattr(face, "det_score", 0.0))
            width, height = self._bbox_dimensions(face.bbox)
            if (
                score >= self._config.min_detection_score
                and width >= self._config.min_face_size_px
                and height >= self._config.min_face_size_px
            ):
                qualifying.append((width * height, face))

        if not qualifying:
            raise NoFaceDetectedError(
                "No face meeting minimum confidence and size requirements was detected."
            )

        qualifying.sort(key=lambda item: item[0], reverse=True)
        return qualifying[0][1]

    def _validate_face_quality(self, face: Any) -> None:
        score = float(getattr(face, "det_score", 0.0))
        if not math.isfinite(score) or score < self._config.min_detection_score:
            raise LowQualityFaceError(
                f"Face detection confidence {score:.3f} is below minimum "
                f"{self._config.min_detection_score:.2f}.",
                code="LOW_QUALITY_FACE",
            )

        width, height = self._bbox_dimensions(face.bbox)
        min_size = self._config.min_face_size_px
        if width < min_size or height < min_size:
            raise LowQualityFaceError(
                f"Detected face size {width}x{height}px is below minimum {min_size}x{min_size}px.",
                code="FACE_TOO_SMALL",
            )

    def _extract_normalized_embedding(self, face: Any) -> np.ndarray:
        raw_embedding = getattr(face, "normed_embedding", None)
        if raw_embedding is None:
            raw_embedding = getattr(face, "embedding", None)
        if raw_embedding is None:
            raise FaceExtractionError(
                "Face analyzer did not produce an embedding vector.",
                code="EMBEDDING_EXTRACTION_FAILED",
            )

        vector = np.asarray(raw_embedding, dtype=np.float32).reshape(-1)
        expected_dim = self._config.embedding_dimension
        if vector.shape != (expected_dim,):
            raise FaceExtractionError(
                f"Expected {expected_dim}-dimensional embedding, got shape {vector.shape}.",
                code="INVALID_EMBEDDING_DIMENSION",
            )

        if not np.all(np.isfinite(vector)):
            raise FaceExtractionError(
                "Extracted embedding contains non-finite values.",
                code="INVALID_EMBEDDING_VALUES",
            )

        norm = float(np.linalg.norm(vector))
        if not math.isfinite(norm) or norm <= 0.0:
            raise FaceExtractionError(
                "Extracted embedding has zero norm and cannot be L2-normalized.",
                code="INVALID_EMBEDDING_NORM",
            )

        normalized = (vector / np.float32(norm)).astype(np.float32, copy=False)
        final_norm = float(np.linalg.norm(normalized))
        if abs(final_norm - 1.0) > 1e-4:
            raise FaceExtractionError(
                f"Normalized embedding norm {final_norm:.6f} deviates from unit length.",
                code="INVALID_EMBEDDING_NORM",
            )

        return normalized

    @staticmethod
    def _parse_bbox(raw_bbox: Any) -> tuple[int, int, int, int]:
        coords = np.asarray(raw_bbox, dtype=np.float64).reshape(-1)
        if coords.size < 4:
            raise FaceExtractionError(
                "Detected face is missing bounding box coordinates.",
                code="INVALID_BBOX",
            )
        x1, y1, x2, y2 = (int(round(float(v))) for v in coords[:4])
        return (x1, y1, x2, y2)

    @classmethod
    def _bbox_dimensions(cls, raw_bbox: Any) -> tuple[int, int]:
        x1, y1, x2, y2 = cls._parse_bbox(raw_bbox)
        return (max(0, x2 - x1), max(0, y2 - y1))
