# Plano de execução — Observabilidade do SOS (branch `48-task-observabilidade-do-sos`)

> **Status:** implementado em 2026-12-08 (Fases 1–7 concluídas).
> **Branch:** `48-task-observabilidade-do-sos`
> **ADR:** [`ADR-032`](../adr/032-observabilidade-sos-metricas-logs-correlacao.md)
> **Memória do projeto:** `decisions/observabilidade-sos-metricas-logs-correlacao.md`, `_rules/observabilidade.md` e `notes/plano-observabilidade-sos-48.md` no `ai-memory`.
> **Objetivo:** cumprir o RNF10 e permitir medir o RNF01 de ponta a ponta, com logs estruturados, métricas, correlação, dashboards, alertas e sonda sintética, sem estourar armazenamento.

Este documento é a **fonte de verdade do plano**. Qualquer agente (OpenCode, Claude Code, Codex, agy etc.) deve consultá-lo antes de alterar o caminho crítico do SOS e atualizar o checklist ao concluir cada fase.

---

## 1. Decisões aprovadas pelo operador

| Tema | Decisão |
| --- | --- |
| Logs ponta a ponta | Sim: `correlationId` da abertura do SOS até o ACK, passando por outbox, RabbitMQ, STOMP/Push e encerramento. |
| Exposição do Prometheus | A mais simples: `/actuator/prometheus` na porta 8080, liberado sem JWT, com isolamento de rede e Nginx sem proxy para `/actuator`. |
| Coletor do Loki | Indiferente; usar **Grafana Alloy** (suportado) com pipeline JSON. |
| Retenção | 14 dias para logs de aplicação/SOS; 30 dias para auditoria/segurança. |

## 2. Escopo

### Dentro do escopo
- Métricas Micrometer/Prometheus do SOS, outbox, RabbitMQ, STOMP/Push, escalonamento e conexões WebSocket.
- Logs JSON com `traceId`, `correlationId` e ids de entidade, separados por canal (`app`, `audit`, `security`, `sos`).
- Rotação e retenção de logs; limites de armazenamento no Docker, Loki e Prometheus.
- Sonda sintética isolada, com cliente k6 de exemplo.
- Stack de exemplo: Prometheus, Alertmanager, Loki, Alloy, Grafana e dashboards.
- Alertas da RNF10 (SOS sem reconhecimento, outbox pendente, sonda, escalonamento, DLQ, 5xx).
- Testes, ADR, documentação, runbooks e `ai-memory`.

### Fora do escopo
- Tracing distribuído com OpenTelemetry/collector (avaliar depois, se houver múltiplos serviços).
- Substituir o `audit_log` por logs de arquivo (o banco continua sendo a fonte da verdade).
- Alterar o fluxo funcional do SOS, o contrato público da API ou o app Flutter, exceto o mínimo para a sonda.
- Gerenciamento de logs de containers de terceiros fora da stack MarAberto.

## 3. Estado atual verificado (2026-12-08)

- `spring-boot-starter-actuator` presente; **sem** `micrometer-registry-prometheus`.
- `/actuator/**` exige `ADMIN`; apenas `health,info,metrics` expostos.
- `TraceIdFilter` grava `traceId` no MDC e em `audit_log.trace_id`, mas não propaga para outbox/AMQP/jobs.
- `logback-spring.xml` inexistente; console padrão; Docker sem rotação.
- `emergency_outbox_events` tem `status`, `occurred_at`, `published_at`, `attempts`, `last_error`; publisher com lease, sweep de 5 s e expurgo de `PUBLISHED` em 7 dias.
- `EmergencyCallRegistrar` cria chamado + despachos + outbox na mesma transação; `SosEscalationService` abre anéis; `DispatchService` faz o ACK por compare-and-set.
- `AmqpSosNotifier` usa `correlationId` aleatório; consumidores não colocam correlação no MDC.
- `deploy/observability/` não existe; Nginx não projeta `/actuator`; produção não publica a porta do backend.
- `docs/Requirements.md` RNF10 e `docs/Architecture.md` §14 já descrevem a stack e as metas.
- Próxima migration: `V39` (a `V38` já foi criada na Fase 1).

## 4. Modelo de correlação

```
Requisição HTTP (POST /api/v1/emergency-calls)
  traceId = X-Request-Id (ou UUID)
  correlationId = traceId da abertura
        │
        ▼
emergency_calls.correlation_id
  └─ emergency_outbox_events.correlation_id
        │
        ▼
AMQP correlationId (propriedade da mensagem)
  ├─ q.sos.realtime → STOMP /user/queue/sos
  └─ q.sos.push     → Web Push/FCM
        │
        ▼
ACK / encerramento / escalonamento
  correlationId do chamado + traceId da requisição atual
```

### Campos no MDC/JSON

| Campo | Origem | Uso |
| --- | --- | --- |
| `traceId` | `X-Request-Id` ou UUID por requisição/job | Cruzar com `audit_log.trace_id` e localizar a requisição. |
| `correlationId` | `traceId` da abertura do SOS; persistido no chamado/outbox | Buscar todo o ciclo de vida do SOS. |
| `callId` | id do chamado | Operação de negócio. |
| `dispatchId` | id do despacho | Entrega individual. |
| `outboxEventId` | id do evento | Publicação/retry. |
| `job` / `runId` | nome do job + UUID da execução | Jobs agendados sem requisição HTTP. |
| `stage` | `create`, `outbox_claim`, `publish`, `amqp_consume`, `ack`, `escalation` | Filtrar a etapa. |
| `category` | `app`, `audit`, `security`, `sos` | Separar canais no Loki/Grafana. |

### Regras
- O `TraceIdFilter` aceita `X-Request-Id` e, como fallback, `X-Correlation-Id`; valida com `[A-Za-z0-9._:-]{8,64}` e devolve os dois headers na resposta.
- O `correlationId` do SOS é lido do MDC no `EmergencyCallRegistrar` e gravado no chamado. Se ausente (job/teste), gera UUID.
- O publisher e os consumidores **nunca** dependem de herança de MDC em virtual threads: capturam/reaplicam os valores explicitamente.
- Jobs geram `runId` próprio; cada chamado processado usa o `correlationId` do banco.
- **Nunca** usar `traceId`, `correlationId`, `callId` ou `userId` como label de métrica ou de Loki.

## 5. Catálogo de métricas

Nomes Micrometer em notação pontuada; o Prometheus expõe em `snake_case`.

| Métrica exposta | Tipo | Onde instrumentar | Tags |
| --- | --- | --- | --- |
| `sos_opened_total` | counter | `CreateEmergencyCallService`, após commit, só chamado novo | — |
| `sos_time_to_notify_seconds` | histogram | `EmergencyOutboxPublisher.recordSuccess` (`occurred_at` → `published_at`) | — |
| `sos_time_to_ack_seconds` | histogram | `DispatchService.acknowledge` (`created_at` → `acknowledged_at`) | — |
| `sos_unacked_current` | gauge | refresh agendado contando `DISPATCHED AND synthetic = false` | — |
| `sos_dispatches_by_round_total` | counter | `SosDispatchNotifier.notify` | `round` |
| `sos_dispatch_without_recipient_total` | counter | `EmergencyCallRegistrar` com lista vazia | — |
| `sos_escalation_opened_total` | counter | `SosEscalationService.openNextRing` | `round` |
| `sos_escalation_failures_total` | counter | `SosEscalationService`/`SosEscalationJob` | `reason` |
| `outbox_incomplete_events` | gauge | refresh, para `emergency` e `identity` | `outbox`, `status` |
| `outbox_oldest_pending_age_seconds` | gauge | refresh | `outbox` |
| `amqp_dlq_depth` | gauge | refresh via `RabbitAdmin` (perfil Rabbit) | `queue` |
| `ws_connections_current` | gauge | eventos de sessão STOMP | — |
| `push_delivery_failures_total` | counter | `SosPushDispatcher` | `channel` |
| `sos_amqp_retry_total` | counter | `SosAmqpRetryHelper` | `queue` |
| `sos_amqp_dlq_total` | counter | `SosAmqpRetryHelper` | `queue` |
| `synthetic_sos_probe_duration_seconds` | histogram | sonda | — |
| `synthetic_sos_probe_last_success_timestamp_seconds` | gauge | sonda | — |
| `synthetic_sos_probe_failures_total` | counter | sonda | `reason` |
| `http_server_requests_seconds_*` | automático | Actuator/Micrometer | rota/status |
| `jvm_*`, `hikaricp_*`, `process_*` | automático | Actuator | — |

### Diretrizes
- Histogramas com `publishPercentileHistogram()`:
  - notify: SLOs 0,5 s / 1 s / 2 s / 3 s / 5 s;
  - ack: 5 s / 10 s / 20 s / 30 s / 60 s / 120 s.
- Gauges de banco via `@Scheduled` (10–15 s) atualizando `AtomicLong`/cache; **não** consultar o banco no scrape.
- Múltiplas instâncias:
  - `sos_unacked_current` e `outbox_incomplete_events` são visões do banco → usar `max(...)` no PromQL;
  - `ws_connections_current` é por instância → usar `sum(...)`;
  - a sonda roda em todas as instâncias ou em uma instância dedicada, documentado no runbook.
- `sos_opened_total` e histogramas de negócio **excluem** chamados sintéticos; a sonda tem métricas próprias.
- O nome `*.created` é reservado pelo OpenMetrics para timestamps de criação: o cliente Prometheus remove o sufixo e o contador viraria `sos_total`. Por isso o contador de abertura é `sos.opened` → `sos_opened_total`.
- `outbox_incomplete_events` deve ser registrado com `status="pending"` e `status="failed"`.

## 6. Logs estruturados

### Dependência
- `net.logstash.logback:logstash-logback-encoder:8.1` (Jackson 2.17, Logback 1.5.x, Java 11+).
- **Não** usar 9.x: migra para Jackson 3 e conflita com o Boot 3.3.

### `logback-spring.xml`
- Encoder JSON com: `@timestamp`, `service`, `env`, `version`, `level`, `logger`, `thread`, `message`, `stack_trace`, MDC e `category`.
- Console JSON para o Docker/Loki; arquivos rotativos para o perfil mínimo e retenção local.
- `AsyncAppender` (`queueSize=1024`, `neverBlock=true`, `discardingThreshold=0`).
- Níveis: `INFO` para `com.maraberto`; `WARN` para frameworks barulhentos; `DEBUG` só por env.

### Canais

| Canal | Logger(s) | Arquivo | Retenção |
| --- | --- | --- | --- |
| `app` | demais loggers de `com.maraberto` | `app.json` | 14 dias / ~1 GB |
| `audit` | `com.maraberto.audit` | `audit.json` | 30 dias / ~1 GB |
| `security` | `com.maraberto.identity.infra.security`, `com.maraberto.shared.ratelimit`, `com.maraberto.shared.security` | `security.json` | 30 dias / ~500 MB |
| `sos` | `com.maraberto.emergency`, `com.maraberto.realtime` | `sos.json` | 14 dias / ~1 GB |

- O `audit_log` do PostgreSQL continua sendo a trilha imutável; os arquivos são apoio operacional.
- Todo log de SOS deve carregar `callId` e, quando houver, `correlationId`, `dispatchId`, `stage`, `outcome`.
- Proibido: PII, CPF, e-mail, telefone, coordenadas, payload de outbox, tokens e segredos.
- Erros esperados (broker fora, DLQ etc.) logam a **classe** da exceção, não o payload.

### Retenção e armazenamento
- Docker: `json-file`, `max-size=10m`, `max-file=3` em todos os serviços.
- Logback: `maxHistory` e `totalSizeCap` por canal.
- Loki: retenção 14 dias para app/SOS e 30 dias para auditoria/segurança (se a separação por stream for viável; caso contrário, 30 dias globais e o banco cobre a auditoria de longo prazo).
- Prometheus: 15 dias, com limite de tamanho.
- Outbox: `PUBLISHED` 7 dias (já existe); `FAILED` 30 dias (adicionar).
- Sonda: expurgo de chamados sintéticos após 24 h ou 7 dias (definir no runbook).

## 7. Sonda sintética

### Configuração
```yaml
maraberto:
  observability:
    synthetic-probe:
      enabled: ${SYNTHETIC_PROBE_ENABLED:false}
      interval: ${SYNTHETIC_PROBE_INTERVAL:PT1M}
      timeout: ${SYNTHETIC_PROBE_TIMEOUT:PT10S}
      require-ack: ${SYNTHETIC_PROBE_REQUIRE_ACK:true}
      recipient-user-ids: ${SYNTHETIC_PROBE_RECIPIENT_IDS:}
      latitude: ${SYNTHETIC_PROBE_LAT:-10.985}
      longitude: ${SYNTHETIC_PROBE_LON:-37.048}
      retention: ${SYNTHETIC_PROBE_RETENTION:P1D}
```

### Fluxo
1. O job valida a configuração no boot: se `enabled=true` e `recipient-user-ids` vazio, **falha ao subir** com mensagem clara.
2. Cria `emergency_calls` com `synthetic=true`, `correlationId=probe:<uuid>`, status `DISPATCHED`.
3. Cria `emergency_dispatches` **apenas** para os destinatários de probe.
4. Grava a outbox com tipo próprio de probe (não usa `EmergencyCallDispatched` para não contaminar `sos_time_to_notify_seconds`).
5. Não define `next_escalation_at` (nunca escala para operadores reais).
6. Aguarda `published_at` e, se `require-ack=true`, `acknowledged_at` via polling curto (1 s) dentro do timeout.
7. Registra:
   - `synthetic_sos_probe_duration_seconds` (sucesso);
   - `synthetic_sos_probe_last_success_timestamp_seconds`;
   - `synthetic_sos_probe_failures_total{reason}` (`publish_timeout`, `ack_timeout`, `no_recipients`, `error`).
8. Expurga chamados sintéticos antigos em job separado.

### Cliente de probe
- `perf/k6/synthetic-probe.js`:
  - login como operador de probe;
  - assinatura STOMP em `/user/queue/sos`;
  - cálculo da latência de abertura → frame;
  - ACK em `POST /api/v1/dispatch/calls/{callId}/ack`;
  - opção de exportar métricas para Prometheus (remote write/Pushgateway) ou apenas log.
- O operador de probe precisa existir, ter papel compatível e senha configurada; **não** precisa de plantão aberto para o ACK sintético.
- Se `require-ack=false`, a sonda considera sucesso a publicação e registra a limitação.

### Exclusões obrigatórias
- `DispatchService.OPEN_CALLS_SQL` e `ASSIGNED_CALLS_SQL` (`c.synthetic = false`).
- `SosEscalationService.DUE_CALLS_SQL`.
- Gauge `sos_unacked_current`.
- `OccurrenceRepository.openFromAcknowledgedCall` (não abrir ocorrência de probe).
- Contadores/timers de negócio.

## 8. Stack de exemplo

```
deploy/observability/
├── docker-compose.observability.yml
├── README.md
├── .env.example
├── prometheus/
│   ├── prometheus.yml
│   └── rules/
│       ├── sos-rnf10.yml
│       └── platform.yml
├── alertmanager/
│   └── alertmanager.yml
├── loki/
│   └── loki-config.yml
├── alloy/
│   └── config.alloy
└── grafana/
    ├── provisioning/datasources/datasources.yml
    ├── provisioning/dashboards/dashboards.yml
    └── dashboards/
        ├── sos-rnf10.json
        ├── outbox-rabbit.json
        └── logs-sos.json
```

### Versões verificadas em 2026-12-08
- Prometheus `v3.16.0`
- Loki `v3.7.11`
- Grafana `v13.3.2`
- Alertmanager `v0.35.1`
- Grafana Alloy `v1.22.0`

Fixar as versões no compose; em produção, usar digest.

### Prometheus
- Scrape `backend:8080/actuator/prometheus`, `scrape_interval: 15s`.
- `rule_files` + `alerting` para o Alertmanager.
- Retenção `15d` e limite de tamanho.
- Exemplos de queries com `max(...)` para gauges de banco e `sum(...)` para conexões WS.

### Loki + Alloy
- Loki single-binary, filesystem, retenção configurável, compactor.
- Alloy com `discovery.docker` + `loki.source.docker`; pipeline JSON:
  - labels: `level`, `category`, `service`, `env`;
  - metadata estruturada: `traceId`, `correlationId`, `callId`.
- **Nunca** transformar ids de correlação em label.
- Filtrar containers `maraberto-*`.

### Grafana
- Datasources provisionadas `Prometheus` e `Loki`.
- Dashboards:
  - **SOS RNF01/RNF10**: volume, p50/p95/p99 de notify/ack, `sos_unacked_current`, rodadas, sem destinatário, escalonamento, push, WS, sonda.
  - **Outbox/RabbitMQ**: pendentes, falhos, idade do pendente mais antigo, retry, DLQ.
  - **Logs SOS**: erros/warns por categoria e timeline por `correlationId`.
- Grafana não exposto publicamente por padrão; senha via `GRAFANA_ADMIN_PASSWORD`.

### Alertmanager
- Rota `critical` para webhook (telefone/chat) e `high` para e-mail/webhook.
- Inibição de warnings quando o crítico correspondente estiver ativo.
- Placeholders para segredos; nenhum valor real no repositório.

## 9. Alertas da RNF10

Regras iniciais (`deploy/observability/prometheus/rules/sos-rnf10.yml`):

| Alerta | Expressão | `for` | Severidade |
| --- | --- | --- | --- |
| `SosUnacked` | `max_over_time(sos_unacked_current[20s]) > 0` | 20 s | critical |
| `OutboxBacklog` | `max_over_time(outbox_incomplete_events{status="pending"}[60s]) > 0` | 60 s | critical |
| `OutboxFailed` | `max(outbox_incomplete_events{status="failed"}) > 0` | 5 m | critical |
| `SosNotifyP95` | `histogram_quantile(0.95, sum by (le) (rate(sos_time_to_notify_seconds_bucket[5m]))) > 3` | 5 m | high |
| `SosAckP95` | p95 de `sos_time_to_ack_seconds` > 20 s | 10 m | warning |
| `SosWithoutRecipient` | `increase(sos_dispatch_without_recipient_total[5m]) > 0` | 0 | critical |
| `SosEscalationFailure` | `increase(sos_escalation_failures_total[5m]) > 0` | 0 | critical |
| `SyntheticProbeStale` | `time() - max(synthetic_sos_probe_last_success_timestamp_seconds) > 300` | 5 m | critical |
| `DlqNotEmpty` | `max(amqp_dlq_depth) > 0` | 5 m | high |
| `PushFailures` | `increase(push_delivery_failures_total[10m]) > 0` | 0 | warning |
| `WsNoConnections` | `sum(ws_connections_current) == 0` | 10 m | warning |
| `Http5xxHigh` | taxa de 5xx > 1% | 5 m | high |

> Ajustar `WsNoConnections` para janelas de operação se gerar ruído fora do turno.

## 10. Fases e checklist

### Fase 1 — Base, dependências, correlação e `V38`
- [x] Adicionar `micrometer-registry-prometheus` e `logstash-logback-encoder:8.1` ao `build.gradle` (OSV em 2026-12-08: 0 advisories nos dois artefatos e nas transitivas não opcionais).
- [x] Criar `shared/observability/CorrelationContext`.
- [x] Atualizar `TraceIdFilter` (`traceId` + `correlationId`, headers).
- [x] Liberar `/actuator/prometheus` no `SecurityConfig` e expor no `application.yml`.
- [x] Criar `V38__observability_correlation_and_synthetic.sql`.
- [x] Adicionar `correlationId` em `EmergencyCall` e `EmergencyOutboxEvent`.
- [x] Gravar `correlation_id` no registro do chamado e da outbox.
- [x] Propagar `correlationId` para a propriedade AMQP e para os consumidores.
- [x] Excluir chamados `synthetic` das consultas do console e do escalonamento (base para a Fase 4).

### Fase 2 — Métricas do caminho crítico
- [x] `SosMetrics` (contadores/timers) e instrumentação de criação, despacho, notify, ack e escalonamento.
- [x] `EmergencyMetrics`/`EmergencyGauges` (unacked, outbox, idade do pendente) com refresh agendado.
- [x] `IdentityOutboxMetrics` (gauge `outbox="identity"`).
- [x] `RealtimeMetrics` (push, retry, DLQ) e `WebSocketMetrics`.
- [x] `AmqpSosNotifier` usando o `correlationId` do MDC (Fase 1).
- [x] `SosAmqpRetryHelper` com contadores de retry/DLQ e MDC (herdado do escopo do consumidor).
- [x] `APPLICATION` tags e histogramas HTTP/negócio no `application.yml`.
- [x] Nota de nome: `*.created` colide com o sufixo reservado do OpenMetrics; o contador é `sos_opened_total`.

### Fase 3 — Logs JSON e retenção
- [x] Criar `logback-spring.xml` com canais `app`, `audit`, `security`, `sos`.
- [x] `AsyncAppender`, rotação por tamanho/tempo e `totalSizeCap`.
- [x] Adicionar `category`/`stage`/`outcome` aos logs do SOS.
- [x] Limitar `json-file` do Docker em dev/prod/túnel/WAF.
- [x] Testar que PII/coordenadas não aparecem nos logs (Fase 6).

### Fase 4 — Sonda sintética
- [x] `SyntheticSosProbe` + configuração e validação de boot.
- [x] Tipo de evento de probe na outbox e fluxo de publicação.
- [x] Exclusões em consultas do console, gauge, escalonamento e ocorrências.
- [x] Expurgo de chamados sintéticos.
- [x] `perf/k6/synthetic-probe.js`.
- [x] Alertas `SyntheticProbeStale` e `sos_escalation_failures_total`.

### Fase 5 — Stack de observabilidade
- [x] `deploy/observability/docker-compose.observability.yml`.
- [x] Prometheus, regras e Alertmanager.
- [x] Loki + Alloy.
- [x] Grafana datasources e dashboards.
- [x] `deploy/observability/README.md` e `.env.example`.
- [x] `docker compose config` e `promtool check rules` verdes.

### Fase 6 — Testes e validação
- [x] Testes de métricas com `SimpleMeterRegistry`.
- [x] Teste de `/actuator/prometheus` (200 + nomes das métricas) e de segurança das demais rotas.
- [x] Testes de correlação HTTP → outbox → AMQP → consumidor → ACK.
- [x] Teste de log JSON (campos e ausência de PII).
- [x] Teste da sonda (exclusões e métricas).
- [x] `./gradlew clean check`.
- [x] `npm run lint` e `npm run build` (frontend sem mudança).
- [ ] Subir a stack local, gerar um SOS e seguir o `correlationId` no Loki/Grafana (validação manual em ambiente Docker completo).
- [ ] Simular falha (parar RabbitMQ/consumidor) e validar os alertas (validação manual em ambiente Docker completo).

### Fase 7 — Documentação e memória
- [x] `docs/Architecture.md` §14 (estado implementado).
- [x] `docs/Requirements.md` RNF10 (nota de implementação).
- [x] `AGENTS.md` (ponteiro e convenções).
- [x] `CHANGELOG.md` em `[Unreleased]`.
- [x] `README.md` (como subir a stack local).
- [x] `deploy/runbooks/observabilidade.md` e atualização do runbook do SOS.
- [x] `ai-memory`: decisão, regras e plano atualizados.

## 11. Arquivos previstos

### Backend — novos
- `backend/src/main/java/com/maraberto/shared/observability/CorrelationContext.java`
- `backend/src/main/java/com/maraberto/emergency/application/SosMetrics.java`
- `backend/src/main/java/com/maraberto/emergency/application/EmergencyMetrics.java`
- `backend/src/main/java/com/maraberto/emergency/application/SyntheticSosProbe.java`
- `backend/src/main/java/com/maraberto/emergency/application/SyntheticSosProbeCleanupJob.java`
- `backend/src/main/java/com/maraberto/realtime/infra/RealtimeMetrics.java`
- `backend/src/main/java/com/maraberto/realtime/infra/WebSocketMetrics.java`
- `backend/src/main/resources/logback-spring.xml`
- `backend/src/main/resources/db/migration/V38__observability_correlation_and_synthetic.sql`

### Backend — modificados
- `backend/build.gradle`
- `backend/src/main/resources/application.yml`
- `backend/src/main/resources/application-prod.yml` (se necessário)
- `backend/src/main/java/com/maraberto/shared/observability/TraceIdFilter.java`
- `backend/src/main/java/com/maraberto/identity/infra/security/SecurityConfig.java`
- `backend/src/main/java/com/maraberto/emergency/domain/EmergencyCall.java`
- `backend/src/main/java/com/maraberto/emergency/domain/EmergencyOutboxEvent.java`
- `backend/src/main/java/com/maraberto/emergency/application/CreateEmergencyCallService.java`
- `backend/src/main/java/com/maraberto/emergency/application/EmergencyCallRegistrar.java`
- `backend/src/main/java/com/maraberto/emergency/application/SosDispatchNotifier.java`
- `backend/src/main/java/com/maraberto/emergency/application/EmergencyOutboxPublisher.java`
- `backend/src/main/java/com/maraberto/emergency/application/EmergencyOutboxSweeper.java`
- `backend/src/main/java/com/maraberto/emergency/application/EmergencyOutboxCleanupJob.java`
- `backend/src/main/java/com/maraberto/emergency/application/DispatchService.java`
- `backend/src/main/java/com/maraberto/emergency/application/SosEscalationService.java`
- `backend/src/main/java/com/maraberto/emergency/application/SosEscalationJob.java`
- `backend/src/main/java/com/maraberto/realtime/infra/AmqpSosNotifier.java`
- `backend/src/main/java/com/maraberto/realtime/infra/SosRealtimeAmqpConsumer.java`
- `backend/src/main/java/com/maraberto/realtime/infra/SosPushAmqpConsumer.java`
- `backend/src/main/java/com/maraberto/realtime/infra/SosAmqpRetryHelper.java`
- `backend/src/main/java/com/maraberto/realtime/infra/SosPushDispatcher.java`
- `backend/src/main/java/com/maraberto/occurrences/infra/OccurrenceRepository.java`
- Repositórios de contagem (`EmergencyCallRepository`, `EmergencyOutboxEventRepository`).

### Deploy — novos
- `deploy/observability/docker-compose.observability.yml`
- `deploy/observability/README.md`
- `deploy/observability/.env.example`
- `deploy/observability/prometheus/prometheus.yml`
- `deploy/observability/prometheus/rules/sos-rnf10.yml`
- `deploy/observability/prometheus/rules/platform.yml`
- `deploy/observability/alertmanager/alertmanager.yml`
- `deploy/observability/loki/loki-config.yml`
- `deploy/observability/alloy/config.alloy`
- `deploy/observability/grafana/provisioning/datasources/datasources.yml`
- `deploy/observability/grafana/provisioning/dashboards/dashboards.yml`
- `deploy/observability/grafana/dashboards/sos-rnf10.json`
- `deploy/observability/grafana/dashboards/outbox-rabbit.json`
- `deploy/observability/grafana/dashboards/logs-sos.json`
- `deploy/runbooks/observabilidade.md`
- `perf/k6/synthetic-probe.js`

### Deploy — modificados
- `docker-compose.yml` (rotação de log; opcionalmente profile de observabilidade)
- `docker-compose.prod.yml` (rotação de log e variáveis)
- `.env.example`
- `web/nginx.conf` (negar `/actuator` explicitamente)
- `deploy/runbooks/sos-indisponivel.md`

### Docs
- `docs/adr/032-observabilidade-sos-metricas-logs-correlacao.md` (criado)
- `docs/plan/observabilidade-sos-48.md` (este arquivo)
- `docs/Architecture.md`, `docs/Requirements.md`, `AGENTS.md`, `CHANGELOG.md`, `README.md`.

## 12. Testes e validação

### Comandos
```bash
cd backend && ./gradlew clean check

# Regras e composes
docker run --rm -v "$PWD/deploy/observability/prometheus:/etc/prometheus" \
  --entrypoint promtool prom/prometheus:v3.16.0 \
  check rules /etc/prometheus/rules/*.yml

docker compose -f deploy/observability/docker-compose.observability.yml config

# Subir a stack local e validar
docker compose -f deploy/observability/docker-compose.observability.yml up -d
curl -fsS http://localhost:8080/actuator/prometheus | head
```

### Critérios de aceite
- `/actuator/prometheus` responde 200 e contém as métricas acordadas.
- Um SOS real gera logs com o mesmo `correlationId` na abertura, outbox, publicação, consumo e ACK.
- O Grafana mostra p95 de notify/ack e o painel de outbox.
- Parar o RabbitMQ/consumidor gera `outbox_incomplete_events > 0`, log de falha e alerta (ou estado de alerta visível no Prometheus).
- A sonda sintética aparece no dashboard e alerta quando fica stale.
- Logs não contêm PII/coordenadas; rotação e retenção estão ativas.
- `./gradlew clean check` verde.

## 13. Riscos e mitigação

| Risco | Mitigação |
| --- | --- |
| Volume de log estourar disco | Async, canais, `totalSizeCap`, `json-file` 10 MB × 3, retenção Loki/Prometheus. |
| Cardinalidade de métricas | Só tags de baixa cardinalidade; ids nunca viram label. |
| MDC vazar entre threads | `MDCCloseable` em `try/finally`; reaplicar contexto em virtual threads/consumidores; testes. |
| Sonda notificar operador real | Destinatários configurados, `synthetic=true`, sem escalonamento, filtros em todas as consultas. |
| `/actuator/prometheus` exposto | Nginx sem proxy para `/actuator`; backend de produção sem porta publicada; teste de segurança; management port documentado como alternativa. |
| Sonda sem cliente de ACK | `require-ack` configurável; runbook para subir o k6. |
| Múltiplas instâncias | `max()` para gauges de banco; `sum()` para WS; sonda em todas ou em instância dedicada. |
| Outbox `FAILED` crescer | Expurgo após 30 dias. |
| Encoder incompatível | Pinar 8.1; validar no build. |

## 14. Commits previstos

1. `feat(observability): adiciona Micrometer/Prometheus, correlação e V38`
2. `feat(observability): instrumenta métricas do SOS, outbox, escalonamento e tempo real`
3. `feat(observability): padroniza logs JSON por canal com retenção`
4. `feat(observability): adiciona sonda sintética isolada e alertas de escalonamento`
5. `feat(deploy): adiciona stack de exemplo Prometheus/Grafana/Loki/Alertmanager`
6. `test(observability): cobre métricas, correlação, logs e endpoint Prometheus`
7. `docs(observability): ADR-032, arquitetura, runbooks e changelog`

Nenhum commit sem aval explícito do operador (regra do `AGENTS.md`).

## 15. Como retomar

```bash
cd /home/matheuslcz/workspace/MarAberto
git status
git log --oneline -5
```

Consultar no `ai-memory`:
- `decisions/observabilidade-sos-metricas-logs-correlacao.md`
- `_rules/observabilidade.md`
- `notes/plano-observabilidade-sos-48.md`

Ordem de leitura para outro agente:
1. `AGENTS.md`;
2. `docs/adr/032-observabilidade-sos-metricas-logs-correlacao.md`;
3. este plano;
4. `docs/Architecture.md` §14 e `docs/Requirements.md` RNF01/RNF10;
5. `ai-memory` (decisão, regras e plano).

Ao concluir uma fase, marque o checklist, registre no `ai-memory` o que mudou e mantenha este documento como a referência única do plano.
