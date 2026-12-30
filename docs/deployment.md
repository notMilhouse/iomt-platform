# Production Deployment Guide

## 1. Prerequisites
- Docker Engine 24+ and Docker Compose v2
- Strong random secrets in `.env` (never reuse defaults from `.env.example`)
- TLS certificates generated via `prod/fog/generate-certs.sh` for MQTTS (`8883`)

## 2. Launching the Production Stack

```bash
cp .env.example .env
# Edit .env with strong POSTGRES_PASSWORD, JWT_SECRET, and MQTT credentials

docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --build --wait
```

## 3. Backups

```bash
docker compose exec -T postgres pg_dump -U "${POSTGRES_USER}" "${POSTGRES_DB}" > backup-$(date +%Y%m%d).sql
```

## 4. Observability
- `HubService` Prometheus metrics: `GET /actuator/prometheus`
- Health checks: `GET /actuator/health`
