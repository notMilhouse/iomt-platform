"""Pydantic v2 HTTP request and response schemas for the Face Inference Service."""

from __future__ import annotations

from pydantic import BaseModel, Field


class HealthResponse(BaseModel):
    """Service readiness and model metadata payload for GET /health."""

    status: str = Field(..., examples=["ok"])
    ready: bool
    modelVersion: str = Field(..., examples=["buffalo_s:w600k_mbf:v1"])
    dimension: int = Field(..., examples=[512])
    provider: str = Field(..., examples=["CPUExecutionProvider"])


class ExtractEmbeddingResponse(BaseModel):
    """Successful face embedding extraction response for POST /v1/embeddings/extract."""

    embedding: list[float]
    dimension: int = Field(..., examples=[512])
    modelVersion: str = Field(..., examples=["buffalo_s:w600k_mbf:v1"])
    detectionConfidence: float = Field(..., ge=0.0, le=1.0, examples=[0.942])
    faceBbox: list[int] = Field(..., min_length=4, max_length=4, examples=[[140, 82, 312, 298]])
    processingTimeMs: int = Field(..., ge=0, examples=[64])


class ErrorResponse(BaseModel):
    """Structured error response returned on 4xx/5xx failures."""

    code: str = Field(..., examples=["NO_FACE_DETECTED"])
    detail: str
