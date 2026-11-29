# Face Inference Service & Shared `face-core` Specification

## 1. Design Goal: Single Source of Truth for Embeddings

Biometric matching only works reliably when **enrollment** (dashboard photo upload) and **identification** (edge webcam capture) produce embeddings from the **exact same vector space**.

To guarantee 100% parity, face detection, landmark alignment, preprocessing, and ONNX inference are packaged into a reusable Python core module (`face_core`) shared by:
1. **Face Inference Service** (`prod/app/inference/`): FastAPI HTTP microservice called by `HubService` during dashboard photo enrollment.
2. **Python Webcam Edge Client** (`prod/edge/simulator/`): Local edge simulator running the identical `face_core` pipeline directly on webcam frames before publishing embeddings over MQTT.

```text
prod/app/inference/
├── pyproject.toml                  # uv-managed Python 3.12+ project
├── Dockerfile                      # Multi-stage container with pre-baked ONNX models
├── face_core/                      # Reusable extraction library
│   ├── __init__.py
│   ├── config.py                   # Model version constants & thresholds
│   ├── models.py                   # Result & error dataclasses
│   └── extractor.py                # FaceExtractor (SCRFD + 5-pt align + MobileFaceNet + L2 norm)
├── service/                        # FastAPI HTTP service wrapper
│   ├── __init__.py
│   ├── main.py                     # App lifespan, /health, /v1/embeddings/extract
│   └── schemas.py                  # Pydantic response/error models
└── tests/
    ├── test_extractor.py
    └── test_api.py
```

---

## 2. ML Pipeline & Model Specification

| Stage | Component | Details |
|---|---|---|
| **Model Pack** | InsightFace `buffalo_s` (ONNX) | Compact, CPU-friendly model pack designed for fast inference on edge/local hardware. |
| **Face Detector** | SCRFD `det_500m.onnx` | Detects face bounding boxes and 5 facial landmarks (eyes, nose, mouth corners). Input size `640×640`. |
| **Face Alignment** | Similarity transform (ArcFace 112×112 template) | Warps detected face using the 5 landmarks into a canonical `112×112` aligned crop. |
| **Feature Extractor** | MobileFaceNet `w600k_mbf.onnx` | Produces a `512`-dimensional `float32` feature vector (~13 MB model, ~30–80 ms on CPU). |
| **Normalization** | L2 Normalization | `v_norm = v / ||v||_2`, guaranteeing unit length for cosine distance in `pgvector`. |
| **Model Version Tag** | `buffalo_s:w600k_mbf:v1` | Persisted alongside every embedding in PostgreSQL and carried in every MQTT weigh-in payload. |

---

## 3. `face_core` Validation & Quality Rules

`FaceExtractor.extract_from_bgr(image_bgr: np.ndarray, *, allow_largest_face: bool = False) -> ExtractionResult`:

1. **Image Integrity**: Validates decoded image is non-empty, 3-channel RGB/BGR, minimum resolution `160×160` px.
2. **Face Count Policy**:
   - **Enrollment mode (`allow_largest_face=False`, default for HTTP service)**:
     - `0` faces detected → raises `NoFaceDetectedError` (`NO_FACE_DETECTED`).
     - `> 1` faces detected → raises `MultipleFacesDetectedError` (`MULTIPLE_FACES_DETECTED`) to prevent enrolling the wrong person.
   - **Edge capture mode (`allow_largest_face=True`, optional for live webcam)**:
     - Selects the highest-area face above minimum bounding box size (`>= 60×60` px) and minimum detection confidence (`>= 0.60`), or raises `NoFaceDetectedError`.
3. **Confidence & Size Gate**:
   - Detection score `< 0.60` → raises `LowQualityFaceError` (`LOW_QUALITY_FACE`).
   - Face bounding box `< 60×60` px → raises `LowQualityFaceError` (`FACE_TOO_SMALL`).
4. **Vector Verification**:
   - Asserts output length is `512`, all values are finite (`np.isfinite`), and `||v||_2 ≈ 1.0`.

---

## 4. FastAPI HTTP Service Contract

### 4.1 `GET /health`
Returns readiness status once ONNX models are loaded into memory during FastAPI lifespan startup.
```json
{
  "status": "ok",
  "ready": true,
  "modelVersion": "buffalo_s:w600k_mbf:v1",
  "dimension": 512,
  "provider": "CPUExecutionProvider"
}
```

### 4.2 `POST /v1/embeddings/extract`
- **Content-Type**: `multipart/form-data`
- **Form Field**: `file` (required; JPEG, PNG, or WebP; max `10 MB`; validated via magic bytes in addition to content-type).
- **Success (`200 OK`)**:
```json
{
  "embedding": [0.0123, -0.0451, "... 512 floats"],
  "dimension": 512,
  "modelVersion": "buffalo_s:w600k_mbf:v1",
  "detectionConfidence": 0.942,
  "faceBbox": [140, 82, 312, 298],
  "processingTimeMs": 64
}
```
- **Error Responses**:
  - `400 Bad Request` (`INVALID_IMAGE`): Unsupported format, corrupted bytes, or empty payload.
  - `413 Payload Too Large` (`FILE_TOO_LARGE`): Exceeds 10 MB.
  - `422 Unprocessable Entity`:
    ```json
    {
      "code": "NO_FACE_DETECTED",
      "detail": "No face with sufficient confidence was detected in the uploaded image."
    }
    ```
    Codes: `NO_FACE_DETECTED`, `MULTIPLE_FACES_DETECTED`, `LOW_QUALITY_FACE`, `FACE_TOO_SMALL`.

---

## 5. Privacy, Performance & Containerization

- **Zero Image Persistence**: Uploaded bytes are decoded directly via `cv2.imdecode(np.frombuffer(...), cv2.IMREAD_COLOR)` in memory. No temporary image files are ever written to disk.
- **Model Caching**: The `Dockerfile` pre-downloads `buffalo_s` into `/app/models` at image build time (or mounts a named Docker volume) so container startups are fast and work offline without external downloads.
- **Concurrency**: Single ONNX session loaded once at startup and executed via `asyncio.to_thread(...)` so FastAPI stays responsive under concurrent requests.
- **Performance Target**: `< 150 ms` per image on standard x86_64 CPU.
