#!/usr/bin/env bash
# Restore a PostgreSQL custom-format dump into the production stack.
# Usage: ./scripts/restore-prod.sh <path/to/postgres_*.dump>
set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "Usage: $0 <path/to/postgres_*.dump>" >&2
  exit 1
fi

DUMP_FILE="$1"
if [[ ! -f "${DUMP_FILE}" ]]; then
  echo "Error: dump file not found: ${DUMP_FILE}" >&2
  exit 1
fi

COMPOSE_ARGS=(-f docker-compose.yml -f docker-compose.prod.yml)
POSTGRES_USER="${POSTGRES_USER:-smart_scale}"
POSTGRES_DB="${POSTGRES_DB:-smart_scale}"

echo "[restore] Restoring ${DUMP_FILE} into database '${POSTGRES_DB}'..."
docker compose "${COMPOSE_ARGS[@]}" exec -T postgres \
  pg_restore -U "${POSTGRES_USER}" -d "${POSTGRES_DB}" --clean --if-exists --no-owner \
  < "${DUMP_FILE}"

echo "[restore] Done."
