#!/usr/bin/env bash
# Restauração de backup lógico do PostgreSQL (MarAberto — RNF14).
# Uso:
#   ./deploy/scripts/restore-postgres.sh /caminho/para/maraberto_maraberto_20261208T030000Z.dump
# Variáveis opcionais:
#   CONTAINER_NAME (padrão: maraberto-postgres)
#   POSTGRES_DB    (padrão: maraberto)
#   POSTGRES_USER  (padrão: maraberto)

set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "Uso: $0 <arquivo.dump>" >&2
  exit 1
fi

DUMP_FILE="$1"
if [[ ! -f "${DUMP_FILE}" ]]; then
  echo "[restore] Arquivo não encontrado: ${DUMP_FILE}" >&2
  exit 1
fi

CONTAINER_NAME="${CONTAINER_NAME:-maraberto-postgres}"
POSTGRES_DB="${POSTGRES_DB:-maraberto}"
POSTGRES_USER="${POSTGRES_USER:-maraberto}"

if [[ -f "${DUMP_FILE}.sha256" ]]; then
  echo "[restore] Verificando SHA-256..."
  sha256sum -c "${DUMP_FILE}.sha256"
fi

echo "[restore] Restaurando '${DUMP_FILE}' em '${POSTGRES_DB}' (container '${CONTAINER_NAME}')..."
docker exec -i "${CONTAINER_NAME}" \
  pg_restore -U "${POSTGRES_USER}" -d "${POSTGRES_DB}" \
  --clean --if-exists --no-owner --no-acl --single-transaction \
  < "${DUMP_FILE}"

echo "[restore] Restauração concluída. Valide /actuator/health e a contagem de registros."
