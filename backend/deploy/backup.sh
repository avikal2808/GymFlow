#!/usr/bin/env bash
# Daily PostgreSQL backup with retention.
# Install as a cron entry:
#   15 2 * * * cd /opt/gymflow && ./deploy/backup.sh >> /var/log/gymflow-backup.log 2>&1
#
# Requires a .env file next to docker-compose.yml (or exported DB_USER / DB_NAME).

set -euo pipefail

cd "$(dirname "$0")/.."

if [[ -f .env ]]; then
  # shellcheck disable=SC1091
  set -a; source .env; set +a
fi

DB_NAME="${DB_NAME:-gymflow}"
DB_USER="${DB_USER:-gymflow}"
BACKUP_DIR="${BACKUP_DIR:-./backups}"
RETENTION_DAYS="${RETENTION_DAYS:-14}"
STAMP="$(date +%Y-%m-%d_%H%M%S)"
TARGET="${BACKUP_DIR}/${DB_NAME}_${STAMP}.dump"

mkdir -p "${BACKUP_DIR}"

docker compose exec -T postgres pg_dump -U "${DB_USER}" -d "${DB_NAME}" -Fc > "${TARGET}"

# Verify the dump is non-empty before reporting success.
if [[ ! -s "${TARGET}" ]]; then
  echo "Backup failed: ${TARGET} is empty" >&2
  exit 1
fi

find "${BACKUP_DIR}" -type f -name "${DB_NAME}_*.dump" -mtime "+${RETENTION_DAYS}" -delete

echo "Backup written to ${TARGET}"
