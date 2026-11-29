"""FastAPI Face Inference Service exposing /health and /v1/embeddings/extract."""

from __future__ import annotations

import asyncio
import logging
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

from fastapi import FastAPI, File, UploadFile, status
from fastapi.responses import JSONResponse
from pydantic_settings import BaseSettings, SettingsConfigDict

from face_core import (
    DEFAULT_MAX_IMAGE_BYTES,
    DEFAULT_PROVIDER,
    EMBEDDING_DIMENSION,
    MIN_DETECTION_SCORE,
    MIN_FACE_SIZE_PX,
    MODEL_PACK,
    MODEL_VERSION,
    FaceCoreConfig,
    FaceExtractionError,
    FaceExtractor,
    InvalidImageError,
    LowQualityFaceError,
    MultipleFacesDetectedError,
    NoFaceDetectedError,
)
from face_core.config import default_models_root
from service.schemas import ErrorResponse, ExtractEmbeddingResponse, HealthResponse

logger = logging.getLogger("face_inference")

_READ_CHUNK_BYTES = 64 * 1024  # 64 KiB


class ServiceSettings(BaseSettings):
    """Runtime settings for the Face Inference HTTP service."""

    model_config = SettingsConfigDict(env_prefix="INFERENCE_", extra="ignore")

    model_pack: str = MODEL_PACK
    model_version: str = MODEL_VERSION
    embedding_dimension: int = EMBEDDING_DIMENSION
    min_detection_score: float = MIN_DETECTION_SCORE
    min_face_size_px: int = MIN_FACE_SIZE_PX
    max_image_bytes: int = DEFAULT_MAX_IMAGE_BYTES
    provider: str = DEFAULT_PROVIDER
    log_level: str = "INFO"

    def to_face_core_config(self) -> FaceCoreConfig:
        """Build an immutable FaceCoreConfig from service settings."""
        return FaceCoreConfig(
            model_pack=self.model_pack,
            model_version=self.model_version,
            embedding_dimension=self.embedding_dimension,
            min_detection_score=self.min_detection_score,
            min_face_size_px=self.min_face_size_px,
            providers=(self.provider,),
            models_root=default_models_root(),
        )


def detect_image_format(data: bytes) -> str | None:
    """Identify allowed image formats (JPEG, PNG, WebP) strictly via magic bytes."""
    if len(data) >= 3 and data[:3] == b"\xff\xd8\xff":
        return "image/jpeg"
    if len(data) >= 8 and data[:8] == b"\x89PNG\r\n\x1a\n":
        return "image/png"
    if len(data) >= 12 and data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        return "image/webp"
    return None


async def _read_bounded_upload(upload: UploadFile, max_bytes: int) -> bytes | None:
    """Read uploaded bytes up to max_bytes; returns None if the stream exceeds max_bytes."""
    chunks: list[bytes] = []
    total = 0
    while True:
        chunk = await upload.read(_READ_CHUNK_BYTES)
        if not chunk:
            break
        total += len(chunk)
        if total > max_bytes:
            return None
        chunks.append(chunk)
    return b"".join(chunks)


def _error_response(status_code: int, code: str, detail: str) -> JSONResponse:
    body = ErrorResponse(code=code, detail=detail)
    return JSONResponse(status_code=status_code, content=body.model_dump())


def create_app(
    *,
    settings: ServiceSettings | None = None,
    extractor: FaceExtractor | None = None,
) -> FastAPI:
    """Create and configure the FastAPI Face Inference Service application."""
    cfg = settings or ServiceSettings()
    logging.basicConfig(
        level=getattr(logging, cfg.log_level.upper(), logging.INFO),
        format="%(asctime)s %(levelname)s [%(name)s] %(message)s",
    )

    @asynccontextmanager
    async def lifespan(application: FastAPI) -> AsyncIterator[None]:
        application.state.ready = False
        application.state.settings = cfg
        try:
            loaded_extractor = (
                extractor
                if extractor is not None
                else await asyncio.to_thread(FaceExtractor, cfg.to_face_core_config())
            )
            application.state.extractor = loaded_extractor
            application.state.ready = True
            logger.info(
                "Face Inference Service ready (modelVersion=%s, dimension=%d, provider=%s)",
                loaded_extractor.config.model_version,
                loaded_extractor.config.embedding_dimension,
                loaded_extractor.provider,
            )
            yield
        finally:
            application.state.ready = False

    application = FastAPI(
        title="Smart Scale Face Inference Service",
        version="1.0.0",
        description=(
            "Ephemeral in-memory face detection, alignment, and 512-d embedding extraction service."
        ),
        lifespan=lifespan,
    )

    @application.get(
        "/health",
        response_model=HealthResponse,
        responses={status.HTTP_503_SERVICE_UNAVAILABLE: {"model": HealthResponse}},
    )
    async def health() -> JSONResponse:
        is_ready = bool(getattr(application.state, "ready", False))
        active_extractor: FaceExtractor | None = getattr(application.state, "extractor", None)

        model_version = (
            active_extractor.config.model_version
            if active_extractor is not None
            else cfg.model_version
        )
        dimension = (
            active_extractor.config.embedding_dimension
            if active_extractor is not None
            else cfg.embedding_dimension
        )
        provider = active_extractor.provider if active_extractor is not None else cfg.provider

        payload = HealthResponse(
            status="ok" if is_ready else "unavailable",
            ready=is_ready,
            modelVersion=model_version,
            dimension=dimension,
            provider=provider,
        )
        code = status.HTTP_200_OK if is_ready else status.HTTP_503_SERVICE_UNAVAILABLE
        return JSONResponse(status_code=code, content=payload.model_dump())

    @application.post(
        "/v1/embeddings/extract",
        response_model=ExtractEmbeddingResponse,
        responses={
            status.HTTP_400_BAD_REQUEST: {"model": ErrorResponse},
            status.HTTP_413_CONTENT_TOO_LARGE: {"model": ErrorResponse},
            status.HTTP_422_UNPROCESSABLE_CONTENT: {"model": ErrorResponse},
            status.HTTP_503_SERVICE_UNAVAILABLE: {"model": ErrorResponse},
        },
    )
    async def extract_embedding(file: UploadFile = File(...)) -> JSONResponse:  # noqa: B008
        active_extractor: FaceExtractor | None = getattr(application.state, "extractor", None)
        if not getattr(application.state, "ready", False) or active_extractor is None:
            return _error_response(
                status.HTTP_503_SERVICE_UNAVAILABLE,
                "SERVICE_NOT_READY",
                "Face inference models are not loaded yet.",
            )

        try:
            image_bytes = await _read_bounded_upload(file, cfg.max_image_bytes)
        finally:
            await file.close()

        if image_bytes is None:
            max_mb = cfg.max_image_bytes / (1024 * 1024)
            return _error_response(
                status.HTTP_413_CONTENT_TOO_LARGE,
                "FILE_TOO_LARGE",
                f"Uploaded image exceeds the maximum allowed size of {max_mb:.1f} MB.",
            )

        if not image_bytes:
            return _error_response(
                status.HTTP_400_BAD_REQUEST,
                "INVALID_IMAGE",
                "Uploaded image file is empty.",
            )

        detected_format = detect_image_format(image_bytes)
        if detected_format is None:
            return _error_response(
                status.HTTP_400_BAD_REQUEST,
                "INVALID_IMAGE",
                "Unsupported image format. Allowed formats: JPEG, PNG, WebP.",
            )

        try:
            result = await asyncio.to_thread(
                active_extractor.extract_from_bytes,
                image_bytes,
                allow_largest_face=False,
            )
        except InvalidImageError as exc:
            return _error_response(status.HTTP_400_BAD_REQUEST, exc.code, exc.detail)
        except (NoFaceDetectedError, MultipleFacesDetectedError, LowQualityFaceError) as exc:
            return _error_response(status.HTTP_422_UNPROCESSABLE_CONTENT, exc.code, exc.detail)
        except FaceExtractionError as exc:
            return _error_response(status.HTTP_422_UNPROCESSABLE_CONTENT, exc.code, exc.detail)
        except Exception:
            logger.exception("Unexpected error during face embedding extraction")
            return _error_response(
                status.HTTP_500_INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "An unexpected error occurred while extracting face embedding.",
            )

        response = ExtractEmbeddingResponse(
            embedding=[float(v) for v in result.embedding.tolist()],
            dimension=result.dimension,
            modelVersion=result.model_version,
            detectionConfidence=result.detection_confidence,
            faceBbox=list(result.face_bbox),
            processingTimeMs=result.processing_time_ms,
        )
        return JSONResponse(status_code=status.HTTP_200_OK, content=response.model_dump())

    return application


app = create_app()
