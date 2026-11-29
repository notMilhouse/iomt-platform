# syntax=docker/dockerfile:1

FROM python:3.12-slim AS builder

COPY --from=ghcr.io/astral-sh/uv:0.13 /uv /uvx /bin/

ENV UV_COMPILE_BYTECODE=1 \
    UV_LINK_MODE=copy \
    UV_PYTHON_DOWNLOADS=never \
    INSIGHTFACE_HOME=/app/models

RUN apt-get update && apt-get install -y --no-install-recommends \
    build-essential \
    libgl1 \
    libglib2.0-0 \
    libgomp1 \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app

COPY pyproject.toml uv.lock* ./
COPY face_core ./face_core
COPY service ./service

RUN uv sync --no-dev --python python3.12

ARG PRELOAD_MODELS=true
RUN mkdir -p /app/models && \
    if [ "$PRELOAD_MODELS" = "true" ]; then \
        /app/.venv/bin/python -c "from face_core import FaceExtractor; FaceExtractor()"; \
    fi

FROM python:3.12-slim AS runtime

ENV PATH="/app/.venv/bin:$PATH" \
    PYTHONUNBUFFERED=1 \
    INSIGHTFACE_HOME=/app/models

RUN apt-get update && apt-get install -y --no-install-recommends \
    libgl1 \
    libglib2.0-0 \
    libgomp1 \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system appuser \
    && useradd --system --gid appuser --home /app appuser

WORKDIR /app

COPY --from=builder --chown=appuser:appuser /app/.venv /app/.venv
COPY --from=builder --chown=appuser:appuser /app/face_core /app/face_core
COPY --from=builder --chown=appuser:appuser /app/service /app/service
COPY --from=builder --chown=appuser:appuser /app/models /app/models

USER appuser

EXPOSE 8000

CMD ["uvicorn", "service.main:app", "--host", "0.0.0.0", "--port", "8000"]
