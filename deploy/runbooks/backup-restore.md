# Runbook — Backup, WAL e Restauração (RNF14)

Objetivo: atender **RPO <= 15 min** e **RTO <= 2 h** no perfil mínimo de produção (`docker-compose.prod.yml`), com teste trimestral de restauração.

## 1. Backup lógico diário (`pg_dump`)

Agende no host (systemd timer ou cron) fora do horário de pico (ex.: 03:00 UTC):

```bash
chmod +x deploy/scripts/backup-postgres.sh deploy/scripts/restore-postgres.sh
BACKUP_DIR=/var/backups/maraberto \
POSTGRES_USER=maraberto \
POSTGRES_DB=maraberto \
./deploy/scripts/backup-postgres.sh
```

- O script gera arquivo em formato custom (`-Fc`), calcula `.sha256`, valida a listagem interna via `pg_restore --list` e aplica retenção (padrão: 14 dias).
- Copie `/var/backups/maraberto` para armazenamento externo (bucket S3 separado ou servidor off-site) com cifragem em repouso.

## 2. Arquivamento contínuo de WAL (RPO <= 15 min)

Para garantir RPO <= 15 min entre backups diários, habilite `archive_mode = on` e `archive_timeout = 900` (15 min) no PostgreSQL com `pg_basebackup` semanal + envio de segmentos WAL para um bucket S3 dedicado (ex.: via `pgBackRest` ou `WAL-G` apontando para bucket fora do host):

```ini
wal_level = replica
archive_mode = on
archive_timeout = 900
archive_command = 'test ! -f /var/backups/maraberto/wal/%f && cp %p /var/backups/maraberto/wal/%f'
```

## 3. Restauração (RTO <= 2 h)

1. Interrompa o backend para evitar escritas concorrentes:
   ```bash
   docker compose -f docker-compose.prod.yml stop backend
   ```
2. Execute a restauração validando o checksum:
   ```bash
   ./deploy/scripts/restore-postgres.sh /var/backups/maraberto/maraberto_maraberto_<TIMESTAMP>.dump
   ```
3. Suba o backend e confirme migrações e saúde:
   ```bash
   docker compose -f docker-compose.prod.yml up -d backend
   curl -fsS http://localhost:8080/api/v1/health || curl -fsS http://localhost:8080/healthz
   ```

## 4. Teste trimestral de restauração

- Suba um container PostgreSQL temporário (`postgis/postgis:16-3.4`) isolado.
- Restaure o dump mais recente e valide:
  - Flyway schema history íntegro;
  - Contagens de `beaches`, `operational_users`, `emergency_calls`, `occurrences`, `audit_log`;
  - Tempo total (RTO medido <= 2 h).
- Registre data, responsável, arquivo testado e tempo total no livro operacional do órgão.
