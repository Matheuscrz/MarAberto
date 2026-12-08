# Runbook — SOS Indisponível ou Sem Entrega em Tempo Real

Objetivo: diagnosticar e restabelecer o fluxo de SOS (criação, outbox, WebSocket/STOMP e push FCM/VAPID).

## 1. Triagem rápida (< 2 min)

1. Verifique a saúde do proxy e da API:
   ```bash
   docker compose -f docker-compose.prod.yml ps
   curl -fsS http://localhost:8080/healthz
   ```
2. Verifique logs recentes do backend buscando erros de banco, outbox ou broker (ou filtre pelo `correlationId` no Loki conforme `deploy/runbooks/observabilidade.md`):
   ```bash
   docker compose -f docker-compose.prod.yml logs --tail=200 backend
   ```

## 2. Diagnóstico por camada

- **Criação de SOS retornando `429` em massa (CGNAT):**
  - Confirme no `web/nginx.conf` o limite `api_sos` (`60r/m`, `burst=30`) e se `X-Forwarded-For` está sendo restaurado pelo `set_real_ip_from` / `TRUSTED_PROXY_REGEX`.
  - Se necessário durante pico excepcional, desligue temporariamente o limite no backend com `SOS_RATE_LIMIT_ENABLED=false` (a idempotência por `clientRequestId` continua ativa).
- **SOS criado no banco, mas guarda-vidas não recebe alerta:**
  - Verifique eventos pendentes na Transactional Outbox (`emergency_outbox_events` com `status = 'PENDING'` ou `attempts > 5`).
  - Se o perfil `rabbit` estiver ativo, cheque saúde do RabbitMQ (`rabbitmq-diagnostics -q ping`). Com RabbitMQ fora, a outbox retém os eventos e o sweeper republica automaticamente quando o broker voltar.
  - Confirme se há plantões ativos e dentro do lease (`shift_sessions` com `ended_at IS NULL` e `last_seen_at` recente).
- **Redis fora do ar:**
  - Por projeto (ADR-001), o rate limit do SOS falha aberto e o cache de mapa degrada. O SOS deve continuar operando normalmente mesmo sem Redis.
