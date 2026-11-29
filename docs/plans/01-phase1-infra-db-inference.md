# Phase 1 Plan: Core Infrastructure, Database & Face Inference Service

**Reference Specs**: [00-system-overview.md](../specs/00-system-overview.md), [01-orchestration-and-contracts.md](../specs/01-orchestration-and-contracts.md), [02-database-and-storage.md](../specs/02-database-and-storage.md), [04-face-inference-service.md](../specs/04-face-inference-service.md)

## Objective

Establish the unified local container environment, PostgreSQL 17 + `pgvector` foundation, and the Python `face-core` + FastAPI Face Inference Service so reliable 512-dimensional face embeddings can be generated identically across the platform.

---

## Task Checklist

### 1.1 Environment & Root Orchestration Setup
- [ ] **T1.1.1**: Create root `.env.example` documenting all service environment variables (`POSTGRES_*`, `MQTT_*`, `INFERENCE_*`, `HUB_*`, `WEB_*`) and ensure `.gitignore` excludes `.env` files across the repository.
- [ ] **T1.1.2**: Author root `docker-compose.yml` defining the shared `smart_scale_net` network and initial services (`postgres`, `mosquitto`, `face-inference`, plus optional `pgadmin` under `profiles: ["tools"]`).
- [ ] **T1.1.3**: Configure consistent Docker healthchecks for `postgres` (`pg_isready -U ${POSTGRES_USER} -d ${POSTGRES_DB}`), `face-inference` (`GET /health`), and `mosquitto`.

### 1.2 Shared `face-core` Python Library (`prod/app/inference/face_core/`)
- [ ] **T1.2.1**: Initialize `prod/app/inference/pyproject.toml` with `uv` (Python `>=3.12`, dependencies: `fastapi`, `uvicorn[standard]`, `python-multipart`, `insightface`, `onnxruntime`, `opencv-python-headless`, `numpy`, `pydantic`, `pydantic-settings`; dev deps: `pytest`, `httpx`, `ruff`).
- [ ] **T1.2.2**: Implement `face_core/config.py` with model constants (`MODEL_PACK = "buffalo_s"`, `MODEL_VERSION = "buffalo_s:w600k_mbf:v1"`, `EMBEDDING_DIMENSION = 512`, `MIN_DETECTION_SCORE = 0.60`, `MIN_FACE_SIZE_PX = 60`).
- [ ] **T1.2.3**: Implement `face_core/models.py` with `ExtractionResult` dataclass and typed exception hierarchy (`FaceExtractionError`, `InvalidImageError`, `NoFaceDetectedError`, `MultipleFacesDetectedError`, `LowQualityFaceError`).
- [ ] **T1.2.4**: Implement `face_core/extractor.py` (`FaceExtractor`) loading InsightFace `buffalo_s` (`det_500m` + `w600k_mbf`), validating image dimensions, enforcing single-face (enrollment) vs largest-face (edge capture) policy, verifying L2-normalized 512-d `float32` output, and operating strictly in memory.

### 1.3 FastAPI Face Inference Service (`prod/app/inference/service/`)
- [ ] **T1.3.1**: Implement `service/schemas.py` with Pydantic v2 models (`ExtractEmbeddingResponse`, `HealthResponse`, `ErrorResponse`).
- [ ] **T1.3.2**: Implement `service/main.py` with FastAPI lifespan model preloading, `GET /health`, and `POST /v1/embeddings/extract` (`multipart/form-data` field `file`, magic-byte MIME validation for JPEG/PNG/WebP, 10 MB size limit, thread-pool execution via `asyncio.to_thread`).
- [ ] **T1.3.3**: Map domain extraction errors cleanly to `400`, `413`, and `422` structured JSON responses.
- [ ] **T1.3.4**: Create `prod/app/inference/Dockerfile` pre-warming the `buffalo_s` ONNX model cache so containers boot offline in seconds.

### 1.4 Verification & Tests
- [ ] **T1.4.1**: Write `prod/app/inference/tests/test_extractor.py` verifying:
  - Same-person photos yield low cosine distance (`< 0.45`).
  - Different-person photos yield high cosine distance (`> 0.55`).
  - Blank/no-face image raises `NoFaceDetectedError`.
  - Multi-face image raises `MultipleFacesDetectedError` in enrollment mode.
  - Returned vector has length `512` and L2 norm within `1.0 ± 1e-4`.
- [ ] **T1.4.2**: Write `prod/app/inference/tests/test_api.py` covering `/health`, valid upload `200`, invalid MIME `400`, oversized upload `413`, and no-face `422`.
- [ ] **T1.4.3**: Verify `docker compose up -d postgres face-inference` starts cleanly with both containers `healthy` and `curl -F "file=@sample.jpg" http://localhost:8000/v1/embeddings/extract` returns a 512-d vector.

---

## Exit Criteria

- `pytest` passes 100% inside `prod/app/inference/`.
- `face-inference` Docker container builds reproducibly and responds healthy on `GET /health`.
- `postgres` (`pgvector:pg17`) starts healthy with `vector` extension available.
