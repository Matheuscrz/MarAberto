# Runbook — Observabilidade do SOS (ADR-032)

Objetivo: consultar logs, métricas, alertas e sonda sintética para diagnosticar falhas no fluxo crítico do SOS.

## 1. Correlação de logs (`traceId` e `correlationId`)

- **`traceId`**: identifica uma requisição HTTP ou execução de job (`TraceIdFilter` aceita `X-Request-Id` / `X-Correlation-Id`).
- **`correlationId`**: nasce na abertura do SOS (`emergency_calls.correlation_id`), acompanha a outbox (`emergency_outbox_events.correlation_id`), a propriedade AMQP e os logs de consumo STOMP/Push, escalonamento e ACK.

No Grafana (**Explore → Loki** ou dashboard **MarAberto — Logs Estruturados SOS**):
```logql
{service="maraberto-backend"} | correlationId="<id-da-operacao>"
```

Canais locais em arquivo (`LOG_DIR`, padrão `logs/`):
- `app.json` — aplicação geral (retenção 14 dias / 1 GB)
- `sos.json` — módulos `emergency` e `realtime` (retenção 14 dias / 1 GB)
- `audit.json` — módulo `audit` (retenção 30 dias / 1 GB; fonte da verdade continua no PostgreSQL `audit_log`)
- `security.json` — segurança e rate limit (retenção 30 dias / 500 MB)

## 2. Resposta aos alertas da RNF10

| Alerta | Ação imediata |
| --- | --- |
| `SosUnacked` | Verificar plantões ativos (`/gestao/equipe`), entregas no console e escalonamento. Se necessário, acionar coordenação. |
| `OutboxBacklog` / `OutboxFailed` | Conferir saúde do RabbitMQ e logs `category="sos" stage="publish"`. Eventos `PENDING` são reenviados automaticamente pelo sweeper quando o broker volta. |
| `SosNotifyP95` (> 3 s) | Inspecionar latência do PostgreSQL, pool HikariCP (`HikariPoolSaturated`) e tempo de resposta do RabbitMQ. |
| `SosWithoutRecipient` | Não há guarda-vidas em plantão nem coordenação ativa na região. Acionar escala operacional. |
| `SosEscalationFailure` | Checar logs de `SosEscalationService` / `SosEscalationJob` (`reason="no_coordinator"` ou `"job_failure"`). |
| `SyntheticProbeStale` | Conferir se o cliente k6 da sonda (`perf/k6/synthetic-probe.js`) está rodando e se o usuário de probe existe e consegue dar ACK. |
| `DlqNotEmpty` | Inspecionar `q.sos.realtime.dlq` e `q.sos.push.dlq` no RabbitMQ e os logs de erro (`category="sos"`). |

## 3. Sonda sintética e múltiplas instâncias

- Gauges baseados no banco (`sos_unacked_current`, `outbox_incomplete_events`) usam `max(...)` no PromQL.
- Conexões WebSocket (`ws_connections_current`) usam `sum(...)` no PromQL.
- A sonda sintética pode rodar em todas as instâncias ou em uma instância dedicada; chamados `synthetic = true` são expurgados automaticamente após `SYNTHETIC_PROBE_RETENTION` (padrão `P1D`).
