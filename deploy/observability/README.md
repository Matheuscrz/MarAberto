# Stack de Observabilidade — MarAberto (ADR-032)

Stack de exemplo para coleta de métricas, alertas, logs JSON e visualização do ciclo completo do SOS:

- **Prometheus `v3.16.0`** — coleta `/actuator/prometheus` a cada 15 s (retenção de 15 dias / 2 GB).
- **Alertmanager `v0.35.1`** — roteamento `critical` e `high` com inibição de `warning`.
- **Loki `v3.7.11`** — retenção de 14 dias para `app`/`sos` e 30 dias para `audit`/`security`.
- **Grafana Alloy `v1.22.0`** — coleta containers `maraberto-*`, extrai `level`, `category`, `service`, `env` como labels e `traceId`, `correlationId`, `callId`, `dispatchId` como *structured metadata*.
- **Grafana `v13.3.2`** — datasources e dashboards provisionados (`SOS RNF01/RNF10`, `Outbox & RabbitMQ`, `Logs Estruturados SOS`).

## Como subir localmente

1. Suba a stack principal do MarAberto (cria a rede `maraberto_default` e o serviço `backend`):

```bash
docker compose up -d
```

2. Copie o arquivo de variáveis e defina uma senha para o Grafana:

```bash
cp deploy/observability/.env.example deploy/observability/.env
```

3. Valide as regras e suba a stack de observabilidade:

```bash
docker compose -f deploy/observability/docker-compose.observability.yml config
docker compose -f deploy/observability/docker-compose.observability.yml --env-file deploy/observability/.env up -d
```

4. Acesse (somente `127.0.0.1` por padrão):
- Grafana: `http://localhost:3001`
- Prometheus: `http://localhost:9090`
- Alertmanager: `http://localhost:9093`

## Sonda sintética isolada

Para validar o fluxo completo com ACK automático via k6:

1. Crie ou escolha um usuário operador dedicado à sonda (não precisa de plantão aberto).
2. No `.env` principal, configure:
   - `SYNTHETIC_PROBE_ENABLED=true`
   - `SYNTHETIC_PROBE_RECIPIENT_IDS=<uuid-do-operador-de-probe>`
3. Execute o cliente k6 para responder ao STOMP e dar ACK:

```bash
k6 run -e BASE_URL=http://localhost:8080 \
       -e PROBE_IDENTIFIER=probe@maraberto.dev \
       -e PROBE_PASSWORD='...' \
       perf/k6/synthetic-probe.js
```
