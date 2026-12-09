#!/usr/bin/env bash
# Backup lógico diário do PostgreSQL (MarAberto — RNF14).
# Uso:
#   BACKUP_DIR=/var/backups/maraberto ./deploy/scripts/backup-postgres.sh
# Variáveis opcionais:
#   CONTAINER_NAME (padrão: maraberto-postgres)
#   POSTGRES_DB    (padrão: maraberto)
#   POSTGRES_USER  (padrão: maraberto)
#   RETENTION_DAYS (padrão: 14)

set -euo pipefail

CONTAINER_NAME="${CONTAINER_NAME:-maraberto-postgres}"
POSTGRES_DB="${POSTGRES_DB:-maraberto}"
POSTGRES_USER="${POSTGRES_USER:-maraberto}"
BACKUP_DIR="${BACKUP_DIR:-./backups/postgres}"
RETENTION_DAYS="${RETENTION_DAYS:-14}"

TIMESTAMP="$(date -u +%Y%m%dT%H%M%SZ)"
OUT_FILE="${BACKUP_DIR}/maraberto_${POSTGRES_DB}_${TIMESTAMP}.dump"

mkdir -p "${BACKUP_DIR}"
umask 077

echo "[backup] Gerando dump de '${POSTGRES_DB}' via container '${CONTAINER_NAME}'..."
docker exec "${CONTAINER_NAME}" \
  pg_dump -U "${POSTGRES_USER}" -d "${POSTGRES_DB}" -Fc --no-owner --no-acl \
  > "${OUT_FILE}"

sha256sum "${OUT_FILE}" > "${OUT_FILE}.sha256"

# Valida integridade estrutural do arquivo custom-format antes de considerar concluído.
docker exec -i "${CONTAINER_NAME}" pg_restore --list < "${OUT_FILE}" > /dev/null

echo "[backup] Dump validado: ${OUT_FILE}"

if [[ "${RETENTION_DAYS}" =~ ^[0-9]+$ ]] && (( RETENTION_DAYS > 0 )); then
  find "${BACKUP_DIR}" -maxdepth 1 -type f \( -name "maraberto_*.dump" -o -name "maraberto_*.dump.sha256" \) \
    -mtime +"${RETENTION_DAYS}" -delete
fi
