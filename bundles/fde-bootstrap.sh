#!/usr/bin/env bash
set -euo pipefail

BUNDLE=""
DRY_RUN=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --bundle)
      BUNDLE="$2"
      shift 2
      ;;
    --dry-run)
      DRY_RUN=1
      shift
      ;;
    *)
      echo "Usage: $0 --bundle <hospital-ward|factory-floor|livestock-barn> [--dry-run]" >&2
      exit 1
      ;;
  esac
done

if [[ -z "$BUNDLE" ]]; then
  echo "Error: --bundle is required (hospital-ward | factory-floor | livestock-barn)" >&2
  exit 1
fi

BUNDLE_FILE="bundles/${BUNDLE}.yaml"
if [[ ! -f "$BUNDLE_FILE" ]]; then
  echo "Error: Bundle file not found: $BUNDLE_FILE" >&2
  exit 1
fi

echo "[fde-bootstrap] Selected vertical bundle: $BUNDLE ($BUNDLE_FILE)"
if [[ ! -f ".env" ]]; then
  echo "[fde-bootstrap] WARNING: .env not found (copy .env.example -> .env and set strong secrets before live deploy)"
fi

CMD="docker compose -f docker-compose.yml"
if [[ -f "docker-compose.prod.yml" ]]; then
  CMD="$CMD -f docker-compose.prod.yml"
fi
CMD="$CMD up -d --build --wait"

if [[ "$DRY_RUN" -eq 1 ]]; then
  echo "[fde-bootstrap] DRY RUN — would execute:"
  echo "  $CMD"
  exit 0
fi

exec $CMD
