# Relatório de Performance, Engenharia do Caos, EXPLAIN ANALYZE e Restore (#108)

**Data:** 2026-12-15  
**Escopo:** Issue #108 (RNF01, RNF08, RNF14) — Topologia HA local (`docker-compose.chaos.yml` + `deploy/chaos/nginx-lb.conf`), testes k6, experimentos de engenharia do caos, planos de execução PostgreSQL e drill de backup/restore.

---

## 1. Topologia HA Utilizada nos Testes

- **Proxy Reverso / Load Balancer (`maraberto-chaos-proxy`):** `nginxinc/nginx-unprivileged:1.27-alpine` (`64m`), porta `8088`, com `proxy_next_upstream error timeout http_502 http_503 http_504` (`max_fails=2 fail_timeout=5s`).
- **Backend (`maraberto-backend-1`, `maraberto-backend-2`):** 2 réplicas `maraberto-backend:latest` (`512m` cada, `JAVA_TOOL_OPTIONS="-Xmx320m -Xms128m -XX:MaxMetaspaceSize=160m"`).
- **Frontend (`maraberto-web-1`, `maraberto-web-2`):** 2 réplicas `maraberto-web:latest` (`64m` cada).
- **Persistência / Mensageria / Storage:** PostgreSQL 16 + PostGIS 3.4, Redis 7, RabbitMQ e Garage S3.

---

## 2. Resultados dos Testes de Carga (`k6`)

| Script | Alvo | VUs / Taxa | Requisições | Falhas HTTP | Latência `p(95)` | Observações |
| --- | --- | --- | --- | --- | --- | --- |
| `perf/k6/load-test.js` | `http://127.0.0.1:8088` | 82 VUs máx (`2m`) | 25.125 (`208.8 req/s`) | 0% no mapa público (25.005/25.005 `200 OK`); 120 em `/actuator/health` (bloqueado na borda) | **7.05 ms** (`avg 3.65 ms`, `max 387.28 ms`) | Muito abaixo do SLA (`p95 < 500 ms`). |
| `perf/k6/geospatial-gist.js` | `http://127.0.0.1:8088` | 60 VUs máx (`1m40s`) | 33.316 (`332.5 req/s`) | **0.00%** (33.316/33.316 `200 OK`) | **5.44 ms** (`avg 2.42 ms`, `max 73.20 ms`) | Consultas `ST_DWithin` / GiST distribuídas sem cache hit artificial. |
| `perf/k6/sos-spike-ws.js` | `http://127.0.0.1:8088` | Até 10 SOS/s + STOMP (`1m35s`) | 400 (`399` SOS criados) | 0.25% (1 falha no teardown/conexão) | **30.43 ms** (`sos_write_latency`, `avg 39.63 ms`) | Transactional Outbox absorveu o pico de escrita SOS. |
| `perf/k6/synthetic-probe.js` | `http://127.0.0.1:8088` | 1 VU (`15s`, `operador@maraberto.dev`) | 2 sessões WS | **0.00%** (`ws upgrade 101` 100%) | — | Handshake WebSocket STOMP validado via proxy reverso. |

---

## 3. Experimentos de Engenharia do Caos

### 3.1 Queda simultânea de `backend-2` e `web-2` sob carga
- **Ação:** `docker stop maraberto-backend-2 maraberto-web-2` durante execução contínua de `k6` (`20 VUs`, `20s`, ~299 req/s) em `/api/v1/beaches` e `/`.
- **Resultado:** **6.832 requisições**, **`0.00%` de falhas** (`api 200` 100%, `web 200` 100%), `p(95) = 6.67 ms`, `max = 3 s` (tempo de `proxy_connect_timeout` na requisição em voo redirecionada para `backend-1`/`web-1` via `proxy_next_upstream`).

### 3.2 Queda e recuperação do RabbitMQ (`maraberto-rabbitmq`)
- **Ação:** `docker stop maraberto-rabbitmq` → envio de `POST /api/v1/emergency-calls` (`clientRequestId=9187c86d-1255-4254-a8f6-15488f2296c8`) → consulta em `emergency_outbox_events` → `docker start maraberto-rabbitmq` → nova consulta após 18s.
- **Resultado:**
  - Durante a queda: API respondeu **`201 Created`** (`callId=94476475-1d5c-4633-9c53-316b9a2c54bf`), eventos ficaram retidos em `emergency_outbox_events` com `status = PENDING`, `attempts = 10`, `last_error = AmqpIOException`.
  - Após retorno do RabbitMQ: sweeper drenou automaticamente ambos os eventos para **`status = PUBLISHED`** (`attempts = 13`, `published_at = 2026-12-15 12:23:50Z`).

### 3.3 Queda do Redis (`maraberto-redis`) — Cache e Blacklist JWT
- **Ação:** Login (`operador@maraberto.dev`) → `docker stop maraberto-redis` → leitura pública e autenticada → `POST /api/v1/auth/logout` (`204`) → 4 requisições autenticadas subsequentes com o mesmo token pelo load balancer.
- **Resultado:**
  - Endpoints públicos (`beaches: 200`) e autenticados (`shift: 404`, sem erro 500) continuaram operacionais sem cache.
  - **Achado de HA na blacklist JWT:** das 4 tentativas pós-logout sem Redis, 1 retornou `401 Unauthorized` (quando caiu na réplica que processou o logout e gravou no mapa em memória local do `TokenRevocationService`) e 3 retornaram `404` (aceitas na réplica irmã, que não enxerga a blacklist em memória da primeira).
  - **Correção aplicada (`V43__identity_revoked_tokens_fallback.sql`):** implementado fallback opcional em PostgreSQL no `TokenRevocationService` (habilitado por padrão via `maraberto.security.jwt.db-fallback-enabled=true`), acionado apenas quando o Redis está indisponível para manter a revogação (`jti` e corte por usuário) consistente entre réplicas sem impactar o caminho feliz.

### 3.4 Queda do Object Storage S3 (`maraberto-garage`)
- **Ação:** `docker stop maraberto-garage` → requisição pública (`/api/v1/beaches`) e requisição de mídia (`GET /api/v1/media/63f32476-ac95-4dad-bedd-1c6744583a49`).
- **Resultado:**
  - API pública permaneceu **`200 OK`**.
  - Endpoint de mídia respondeu de forma controlada em RFC 9457: **`503 Service Unavailable`** (`https://maraberto.org/problems/storage-unavailable`, `"Armazenamento indisponível"`), sem quedas nem vazamento de stacktrace.

---

## 4. Análise `EXPLAIN (ANALYZE, BUFFERS)`

| Consulta | Plano observado | Tempo | Diagnóstico / Recomendação |
| --- | --- | --- | --- |
| Busca geoespacial `beaches` (`ST_DWithin` 30 km, `active = true`) | `Index Scan using idx_beaches_boundary_geog` | **19.157 ms** | Usa o índice GiST em `(boundary)::geography`; apenas 2 linhas filtradas após bounding box. |
| Fila SOS aberta (`emergency_calls` em `DISPATCHED`, `ACKNOWLEDGED`, `EN_ROUTE`, `ON_SCENE`, `ORDER BY created_at DESC, id DESC LIMIT 50`) | `Index Scan Backward using idx_emergency_calls_open` + `Incremental Sort` | **0.077 ms** (410 linhas) | Índice parcial `idx_emergency_calls_open` está só em `(created_at)`. Em escala maior, criar/ajustar para `(created_at DESC, id DESC)` elimina o `Incremental Sort`. |
| Ocorrências paginadas (`ORDER BY occurred_at DESC, number DESC LIMIT 30`) | `Seq Scan` + `Sort` (16 linhas na base local) | **0.026 ms** | Base local pequena justifica `Seq Scan`; índice `idx_occ_occurred_number (occurred_at DESC, number DESC)` já existe para bases volumosas. |
| Janela de ocupação (`occupancy_samples`, últimos 30 min) | `Seq Scan` + `GroupAggregate` (0 linhas na base local) | **0.031 ms** | Índices `idx_occupancy_created` e `idx_occupancy_beach_window_cov` já existem para bases volumosas. |

---

## 5. Drill de Backup e Restore (RNF14)

- **Backup:** `deploy/scripts/backup-postgres.sh` gerou `maraberto_maraberto_20261215T122539Z.dump` com validação `pg_restore --list` e checksum SHA-256.
- **Restore isolado:** `deploy/scripts/restore-postgres.sh` executado contra container isolado `postgis/postgis:16-3.4` (`CONTAINER_NAME=maraberto-restore-drill`, `mem_limit=256m`).
- **Métricas medidas:**
  - **RTO medido:** **8 segundos** (meta RNF14: `<= 2 h`).
  - **RPO alvo:** **<= 15 min** (via arquivamento contínuo de WAL `archive_timeout = 900`, `deploy/runbooks/backup-restore.md`).
  - **Integridade validada:** `42` migrations aplicadas com sucesso em `flyway_schema_history`; contagens preservadas (`beaches=32`, `operational_users=8`, `emergency_calls=411`, `occurrences=16`, `audit_log=133`).
