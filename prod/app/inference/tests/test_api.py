"""HTTP API tests for the FastAPI Face Inference Service."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any

import cv2
import numpy as np
import pytest
from fastapi.testclient import TestClient

from face_core import EMBEDDING_DIMENSION, MODEL_VERSION, FaceExtractor
from service.main import ServiceSettings, create_app


@dataclass
class FakeFace:
    bbox: np.ndarray
    det_score: float
    normed_embedding: np.ndarray


class FakeAnalyzer:
    def __init__(self, faces: list[FakeFace]) -> None:
        self._faces = faces

    def get(self, img: np.ndarray) -> list[Any]:
        return list(self._faces)


def _unit_vector(seed: int = 1) -> np.ndarray:
    rng = np.random.default_rng(seed)
    vec = rng.standard_normal(EMBEDDING_DIMENSION).astype(np.float32)
    return (vec / np.linalg.norm(vec)).astype(np.float32)


def _make_encoded_image(ext: str = ".jpg", width: int = 320, height: int = 320) -> bytes:
    image = np.full((height, width, 3), 120, dtype=np.uint8)
    ok, encoded = cv2.imencode(ext, image)
    assert ok
    return encoded.tobytes()


def _build_extractor(faces: list[FakeFace]) -> FaceExtractor:
    return FaceExtractor(analyzer=FakeAnalyzer(faces))


class TestHealthEndpoint:
    def test_health_returns_200_when_ready(self) -> None:
        app = create_app(extractor=_build_extractor([]))
        with TestClient(app) as client:
            response = client.get("/health")

        assert response.status_code == 200
        body = response.json()
        assert body == {
            "status": "ok",
            "ready": True,
            "modelVersion": MODEL_VERSION,
            "dimension": EMBEDDING_DIMENSION,
            "provider": "CPUExecutionProvider",
        }

    def test_health_returns_503_when_not_ready(self) -> None:
        app = create_app(extractor=_build_extractor([]))
        with TestClient(app) as client:
            app.state.ready = False
            response = client.get("/health")

        assert response.status_code == 503
        body = response.json()
        assert body["status"] == "unavailable"
        assert body["ready"] is False


class TestExtractEndpoint:
    @pytest.mark.parametrize(
        ("ext", "filename", "mime"),
        [
            (".jpg", "portrait.jpg", "image/jpeg"),
            (".png", "portrait.png", "image/png"),
            (".webp", "portrait.webp", "image/webp"),
        ],
    )
    def test_valid_image_formats_return_200_and_normalized_vector(
        self,
        ext: str,
        filename: str,
        mime: str,
    ) -> None:
        face = FakeFace(
            bbox=np.array([140.0, 82.0, 312.0, 298.0], dtype=np.float32),
            det_score=0.942,
            normed_embedding=_unit_vector(7),
        )
        app = create_app(extractor=_build_extractor([face]))
        payload = _make_encoded_image(ext)

        with TestClient(app) as client:
            response = client.post(
                "/v1/embeddings/extract",
                files={"file": (filename, payload, mime)},
            )

        assert response.status_code == 200
        body = response.json()
        assert body["dimension"] == EMBEDDING_DIMENSION
        assert len(body["embedding"]) == EMBEDDING_DIMENSION
        norm = float(np.linalg.norm(np.asarray(body["embedding"], dtype=np.float32)))
        assert abs(norm - 1.0) <= 1e-4
        assert body["modelVersion"] == MODEL_VERSION
        assert body["detectionConfidence"] == pytest.approx(0.942, abs=1e-4)
        assert body["faceBbox"] == [140, 82, 312, 298]
        assert isinstance(body["processingTimeMs"], int)
        assert body["processingTimeMs"] >= 0

    def test_empty_file_returns_400(self) -> None:
        app = create_app(extractor=_build_extractor([]))
        with TestClient(app) as client:
            response = client.post(
                "/v1/embeddings/extract",
                files={"file": ("empty.jpg", b"", "image/jpeg")},
            )

        assert response.status_code == 400
        assert response.json()["code"] == "INVALID_IMAGE"

    def test_invalid_mime_magic_bytes_returns_400(self) -> None:
        app = create_app(extractor=_build_extractor([]))
        with TestClient(app) as client:
            response = client.post(
                "/v1/embeddings/extract",
                files={"file": ("fake.jpg", b"not-a-real-image-file", "image/jpeg")},
            )

        assert response.status_code == 400
        assert response.json()["code"] == "INVALID_IMAGE"

    def test_corrupted_jpeg_bytes_returns_400(self) -> None:
        app = create_app(extractor=_build_extractor([]))
        with TestClient(app) as client:
            response = client.post(
                "/v1/embeddings/extract",
                files={"file": ("broken.jpg", b"\xff\xd8\xff\x00broken-bytes", "image/jpeg")},
            )

        assert response.status_code == 400
        assert response.json()["code"] == "INVALID_IMAGE"

    def test_oversized_upload_returns_413(self) -> None:
        settings = ServiceSettings(max_image_bytes=1024)
        app = create_app(settings=settings, extractor=_build_extractor([]))
        oversized = b"\xff\xd8\xff" + (b"\x00" * 2048)

        with TestClient(app) as client:
            response = client.post(
                "/v1/embeddings/extract",
                files={"file": ("large.jpg", oversized, "image/jpeg")},
            )

        assert response.status_code == 413
        assert response.json()["code"] == "FILE_TOO_LARGE"

    def test_no_face_returns_422(self) -> None:
        app = create_app(extractor=_build_extractor([]))
        payload = _make_encoded_image(".jpg")

        with TestClient(app) as client:
            response = client.post(
                "/v1/embeddings/extract",
                files={"file": ("blank.jpg", payload, "image/jpeg")},
            )

        assert response.status_code == 422
        assert response.json()["code"] == "NO_FACE_DETECTED"

    def test_multiple_faces_returns_422(self) -> None:
        faces = [
            FakeFace(
                bbox=np.array([20, 20, 120, 140]),
                det_score=0.95,
                normed_embedding=_unit_vector(1),
            ),
            FakeFace(
                bbox=np.array([150, 30, 260, 160]),
                det_score=0.91,
                normed_embedding=_unit_vector(2),
            ),
        ]
        app = create_app(extractor=_build_extractor(faces))
        payload = _make_encoded_image(".jpg")

        with TestClient(app) as client:
            response = client.post(
                "/v1/embeddings/extract",
                files={"file": ("group.jpg", payload, "image/jpeg")},
            )

        assert response.status_code == 422
        assert response.json()["code"] == "MULTIPLE_FACES_DETECTED"

    def test_low_confidence_face_returns_422(self) -> None:
        face = FakeFace(
            bbox=np.array([60, 60, 200, 220]),
            det_score=0.45,
            normed_embedding=_unit_vector(3),
        )
        app = create_app(extractor=_build_extractor([face]))
        payload = _make_encoded_image(".jpg")

        with TestClient(app) as client:
            response = client.post(
                "/v1/embeddings/extract",
                files={"file": ("blurry.jpg", payload, "image/jpeg")},
            )

        assert response.status_code == 422
        assert response.json()["code"] == "LOW_QUALITY_FACE"

    def test_small_face_returns_422_face_too_small(self) -> None:
        face = FakeFace(
            bbox=np.array([100, 100, 140, 145]),
            det_score=0.95,
            normed_embedding=_unit_vector(4),
        )
        app = create_app(extractor=_build_extractor([face]))
        payload = _make_encoded_image(".jpg")

        with TestClient(app) as client:
            response = client.post(
                "/v1/embeddings/extract",
                files={"file": ("distant.jpg", payload, "image/jpeg")},
            )

        assert response.status_code == 422
        assert response.json()["code"] == "FACE_TOO_SMALL"
