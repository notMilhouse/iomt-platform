#!/usr/bin/env bash
# Backup PostgreSQL (with pgvector) and Mosquitto data for the production stack.
# Usage: ./scripts/backup-prod.sh [BACKUP_DIR]
set -euo pipefail

BACKUP_DIR="${1:-./backups}"
RETENTION_DAYS="${BACKUP_RETENTION_DAYS:-7}"
TIMESTAMP="$(date -u +%Y%m%dT%H%M%SZ)"
COMPOSE_ARGS=(-f docker-compose.yml -f docker-compose.prod.yml)

mkdir -p "${BACKUP_DIR}"

POSTGRES_USER="${POSTGRES_USER:-smart_scale}"
POSTGRES_DB="${POSTGRES_DB:-smart_scale}"
DB_DUMP="${BACKUP_DIR}/postgres_${POSTGRES_DB}_${TIMESTAMP}.dump"
MQTT_ARCHIVE="${BACKUP_DIR}/mosquitto_data_${TIMESTAMP}.tar.gz"

echo "[backup] Dumping PostgreSQL database '${POSTGRES_DB}' -> ${DB_DUMP}"
docker compose "${COMPOSE_ARGS[@]}" exec -T postgres \
  pg_dump -U "${POSTGRES_USER}" -d "${POSTGRES_DB}" --format=custom --no-owner \
  > "${DB_DUMP}"

echo "[backup] Archiving Mosquitto data -> ${MQTT_ARCHIVE}"
docker compose "${COMPOSE_ARGS[@]}" exec -T mosquitto \
  tar -czf - -C /mosquitto/data . \
  > "${MQTT_ARCHIVE}"

echo "[backup] Pruning backups older than ${RETENTION_DAYS} days in ${BACKUP_DIR}"
find "${BACKUP_DIR}" -maxdepth 1 -type f \( -name 'postgres_*.dump' -o -name 'mosquitto_data_*.tar.gz' \) -mtime +"${RETENTION_DAYS}" -delete

echo "[backup] Completed successfully:"
ls -lh "${DB_DUMP}" "${MQTT_ARCHIVE}"
