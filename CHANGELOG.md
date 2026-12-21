# Changelog

Todas as mudanças notáveis do projeto **MarAberto** são documentadas neste arquivo.

O formato segue o padrão [Keep a Changelog](https://keepachangelog.com/pt-BR/1.1.0/), e o versionamento segue [Semantic Versioning](https://semver.org/lang/pt-BR/).

## [Unreleased]

### Adicionado
- **Relatórios PDF assíncronos da coordenação (RF44 / issue #131 / ADR-035):**
  - Nova aba **Relatórios PDF** em `/gestao/analytics` para selecionar datas inicial e final (inclusivas), área e camada do mapa de calor, acompanhar a fila e baixar o relatório completo.
  - Endpoints `POST/GET /api/v1/management/analytics/reports`, `GET .../{id}` e `GET .../{id}/download` (somente `COORDINATOR`/`ADMIN`, `Cache-Control: no-store`, erros RFC 9457, download auditado e escopo por solicitante).
  - Geração assíncrona com `FOR UPDATE SKIP LOCKED`, lock consultivo, transação somente leitura `REPEATABLE READ` com `statement_timeout`, retentativa até 3 tentativas e limpeza automática de PDFs expirados no object storage.
  - PDF em pt-BR com OpenPDF 3.0.8 (versão fixada e lockfile atualizado) cobrindo todos os blocos analíticos, sem PII nem coordenadas individuais; armazenado no Garage/S3 sob `analytics-reports/AAAA/MM/`.
  - Migração `V44` com a tabela `analytics_reports`, as views canônicas (`analytics_sos_calls_v`, `analytics_occurrences_v`, `analytics_flag_intervals_v`, `analytics_shift_coverage_v`) e a materialized view `analytics_hourly_mv` (refresh concorrente periódico) usada também para otimizar as consultas de analytics e o consolidado diário do relatório.
- **Condições meteorológicas por área de banho (RF30 / issue #106 / ADR-034):**
  - Configuração opcional na área de TI (`/admin/clima`) com escolha de provedor (`OpenWeather` ou `Google Weather`), token cifrado com AES-256-GCM (`SensitiveDataProtector`), TTL configurável (padrão 60 min) e teto diário atômico (padrão 900 consultas/dia) para respeitar cotas gratuitas.
  - Cache compartilhado no PostgreSQL (`V41`, `weather_cache`), coalescência por praia via `ReentrantLock`, recomendações automáticas de segurança (`WeatherRecommendationEngine`) e fallback `stale: true` quando a cota diária esgota ou o provedor falha.
  - Exibição na ficha da praia e no mapa no web e mobile (`GET /api/v1/beaches/{beachId}/weather`).
- **Paginação por cursor em Ocorrências (issue #96):** o `useOccurrences` expõe o `OccurrenceCursor` (`nextCursor`) e a serialização da consulta passa a viver em `occurrences/lib/occurrence-query.ts`; a fusão de páginas (polling da primeira página e "Carregar mais") fica em `occurrence-pagination.ts`, ambos cobertos por testes. Trocar filtro zera o cursor e bloqueia o "Carregar mais" até a nova primeira página, e uma resposta atrasada de outra consulta é descartada.
- **Ciclo do SOS e base móvel (issue #95):**
  - Encerramento do atendimento **no próprio card do SOS** (web e mobile) com formulário enxuto de desfecho + relato, usando o mesmo `close` transacional da ocorrência (`SosCallCloser`, ADR-013 emendada).
  - Expiração automática de base móvel ociosa: sem plantão aberto além de `maraberto.operations.mobile-bases.idle-timeout` (padrão `PT24H`), a estrutura é desativada com `deactivated_at`, motivo, auditoria e evento `PostChanged` (ADR-033).
- **Observabilidade do SOS (RNF10 / ADR-032):**
  - Correlação ponta a ponta com `traceId` e `correlationId` (`V38`, `CorrelationContext`, `TraceIdFilter`, outbox, propriedades AMQP, consumidores STOMP/Push, escalonamento e ACK).
  - Métricas Micrometer/Prometheus (`sos_opened_total`, `sos_time_to_notify_seconds`, `sos_time_to_ack_seconds`, `sos_unacked_current`, `outbox_incomplete_events`, `sos_escalation_failures_total`, `amqp_dlq_depth`, `ws_connections_current`, `push_delivery_failures_total`).
  - Logs estruturados em JSON (`logstash-logback-encoder:8.1` + `logback-spring.xml`) separados nos canais `app`, `audit`, `security` e `sos`, com rotação, `AsyncAppender` e limites de disco no Docker.
  - Sonda sintética isolada (`SyntheticSosProbe`, `SyntheticSosProbeCleanupJob`, `perf/k6/synthetic-probe.js`) excluída de ocorrências, escalonamento, console e métricas de negócio.
  - Stack de exemplo Prometheus, Alertmanager, Loki, Grafana Alloy e Grafana com regras de alerta da RNF10 e dashboards em `deploy/observability/`, além do runbook `deploy/runbooks/observabilidade.md`.

## [1.1.0] - 2026-12-02

### Adicionado
- **Aplicativo Mobile Flutter (`mobile/`):** lançamento da primeira versão nativa para Android/iOS, substituindo o Capacitor:
  - Área pública com mapa interativo, praias, setores, central Aprender e acionamento de SOS.
  - Autenticação para guarda-vidas (`LIFEGUARD`) com suporte a MFA, sessão JWT cifrada no Android KeyStore e console operacional.
  - Notificações push via FCM HTTP v1 com OAuth e alarme nativo de SOS (`SosAlarmManager`) para atendimento em campo.
  - Suíte de testes unitários para modelos, sessão JWT/MFA, praias e telas operacionais.
- **Zonas de Risco e Camadas no Mapa:**
  - API de gestão de zonas de risco no módulo `beaches` com testes automatizados.
  - Tela de gestão de zonas de risco na coordenação (`/gestao`) e operação (`/operador`).
  - Seletor de camadas público e ficha de zonas de risco no mapa.
- **MFA e Recuperação de Conta:**
  - Dispositivos confiáveis para MFA por 30 dias (`V31`).
  - Regeneração de códigos de recuperação e reset administrativo de MFA.
  - Fluxo de recuperação de senha e de MFA por e-mail via Transactional Outbox e RabbitMQ Stream (`V30`, `V33`).
- **Privacidade:** página pública de Política de Privacidade e link na tela Sobre.

### Alterado
- **Ordenação dos alertas do SOS:** fila aberta e atendimento em curso continuam `created_at`/`acknowledged_at DESC` com empate por `id` no backend, e o cliente web/mobile reaplica a mesma ordem (fila, atendimento e alerta) para não depender do transporte (RF15).
- **Filtro por proximidade (30 km):** carga do mapa público, postos, bandeiras e alertas filtrados por raio de até 30 km do usuário, com ordenação por distância e centralização ao selecionar.
- **Frontend exclusivamente Web/PWA (`web/`):** remoção completa do Capacitor e suas dependências de empacotamento nativo.

### Corrigido
- Ajustes na CSP do Nginx para permitir thumbnails do YouTube no PWA.
- Correção no mapeamento KML de áreas de banho de Sergipe.
- Correções de segurança, complexidade cognitiva e qualidade apontadas pelo SonarQube no frontend, Android e configurações de build.
