-- V44: relatórios PDF assíncronos para prestação de contas (issue #131) e
-- views/materialized view de apoio ao módulo analytics (RF16/RF44).
--
-- 1) Tabela `analytics_reports`: fila e metadados dos relatórios exportados,
--    com parâmetros validados, rótulo de escopo congelado no pedido e ponteiro
--    para o objeto no storage (bucket/key).
-- 2) Views canônicas (`analytics_sos_calls_v`, `analytics_occurrences_v`,
--    `analytics_flag_intervals_v`, `analytics_shift_coverage_v`): centralizam
--    a resolução territorial e os derivados usados por analytics e relatórios.
-- 3) Materialized view `analytics_hourly_mv`: consolida SOS e ocorrências por
--    hora UTC e praia (agregados aditivos), atualizada periodicamente com
--    REFRESH MATERIALIZED VIEW CONCURRENTLY. Não é usada pelo caminho crítico
--    do SOS nem para dados que exigem frescor (arquitetura §7.6).

CREATE TABLE analytics_reports (
    id                    UUID PRIMARY KEY,
    requested_by          UUID NOT NULL REFERENCES operational_users (id),
    status                VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    period_from           TIMESTAMPTZ NOT NULL,
    period_to             TIMESTAMPTZ NOT NULL,
    timezone              VARCHAR(64) NOT NULL,
    beach_id              UUID,
    sector_id             UUID,
    scope_label           VARCHAR(240) NOT NULL,
    unrestricted          BOOLEAN NOT NULL DEFAULT FALSE,
    granularity           VARCHAR(8) NOT NULL,
    heatmap_layer         VARCHAR(24) NOT NULL,
    heatmap_nature        VARCHAR(32),
    heatmap_cell_meters   INTEGER NOT NULL,
    storage_bucket        VARCHAR(128) NOT NULL,
    storage_key           VARCHAR(256) NOT NULL UNIQUE,
    content_type          VARCHAR(64) NOT NULL DEFAULT 'application/pdf',
    size_bytes            BIGINT,
    filename              VARCHAR(200) NOT NULL,
    attempts              INTEGER NOT NULL DEFAULT 0,
    error_message         VARCHAR(255),
    created_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    started_at            TIMESTAMPTZ,
    completed_at          TIMESTAMPTZ,
    expires_at            TIMESTAMPTZ,
    CONSTRAINT ck_analytics_reports_status CHECK (
        status IN ('PENDING', 'PROCESSING', 'READY', 'FAILED', 'EXPIRED')
    ),
    CONSTRAINT ck_analytics_reports_period CHECK (period_from < period_to),
    CONSTRAINT ck_analytics_reports_granularity CHECK (
        granularity IN ('HOUR', 'DAY', 'WEEK')
    ),
    CONSTRAINT ck_analytics_reports_heatmap_layer CHECK (
        heatmap_layer IN ('OCCURRENCES', 'SOS_CALLS', 'SOS_GAPS', 'UNMAPPED_SIGNALS', 'RISK_ZONES')
    ),
    CONSTRAINT ck_analytics_reports_heatmap_nature CHECK (
        heatmap_nature IS NULL
        OR heatmap_nature IN ('RESCUE', 'FIRST_AID', 'DROWNING', 'MISSING_PERSON', 'MARINE_ANIMAL', 'OTHER')
    ),
    CONSTRAINT ck_analytics_reports_cell_meters CHECK (heatmap_cell_meters > 0),
    CONSTRAINT ck_analytics_reports_attempts CHECK (attempts >= 0),
    CONSTRAINT ck_analytics_reports_size CHECK (size_bytes IS NULL OR size_bytes >= 0)
);

COMMENT ON TABLE analytics_reports IS
    'Relatórios PDF assíncronos da coordenação: fila de processamento, parâmetros congelados e ponteiro do objeto no storage.';

CREATE INDEX idx_analytics_reports_pending
    ON analytics_reports (created_at)
    WHERE status = 'PENDING';

CREATE INDEX idx_analytics_reports_processing
    ON analytics_reports (started_at)
    WHERE status = 'PROCESSING';

CREATE INDEX idx_analytics_reports_requester
    ON analytics_reports (requested_by, created_at DESC);

CREATE INDEX idx_analytics_reports_expiry
    ON analytics_reports (expires_at)
    WHERE status = 'READY';

-- ============================================================================
-- Views canônicas usadas por analytics e relatórios
-- ============================================================================

-- Chamados SOS reais (sem sondas sintéticas) com a área/setor resolvidos pela
-- ocorrência vinculada ou por contenção espacial no polígono da praia.
CREATE OR REPLACE VIEW analytics_sos_calls_v AS
SELECT c.id,
       c.created_at,
       c.acknowledged_at,
       c.resolved_at,
       c.status,
       c.escalation_step,
       c.location,
       COALESCE(o.beach_id, sb.id) AS beach_id,
       o.beach_sector_id AS sector_id,
       CASE
           WHEN c.acknowledged_at IS NOT NULL
               THEN EXTRACT(EPOCH FROM (c.acknowledged_at - c.created_at))
       END AS ack_seconds,
       CASE
           WHEN c.resolved_at IS NOT NULL AND c.acknowledged_at IS NOT NULL
               THEN EXTRACT(EPOCH FROM (c.resolved_at - c.acknowledged_at))
       END AS resolution_seconds,
       CASE
           WHEN c.resolved_at IS NOT NULL
               THEN EXTRACT(EPOCH FROM (c.resolved_at - c.created_at))
       END AS total_seconds,
       (c.acknowledged_at IS NULL AND c.status <> 'CANCELLED') AS unacked,
       (c.escalation_step > 0) AS escalated
  FROM emergency_calls c
  LEFT JOIN occurrences o ON o.emergency_call_id = c.id
  LEFT JOIN LATERAL (
      SELECT b.id
        FROM beaches b
       WHERE o.beach_id IS NULL
         AND b.active
         AND ST_Contains(b.boundary, CAST(c.location AS geometry))
       ORDER BY b.id
       LIMIT 1
  ) sb ON TRUE
 WHERE c.synthetic = FALSE;

COMMENT ON VIEW analytics_sos_calls_v IS
    'Chamados SOS reais com praia/setor resolvidos e tempos derivados; base das consultas analíticas e do rollup horário.';

CREATE OR REPLACE VIEW analytics_occurrences_v AS
SELECT o.id,
       o.occurred_at,
       o.beach_id,
       o.beach_sector_id,
       o.nature,
       o.status,
       o.outcome_type,
       o.origin,
       o.ciosp_status,
       o.location,
       (o.nature IN ('DROWNING', 'RESCUE')) AS severe
  FROM occurrences o;

COMMENT ON VIEW analytics_occurrences_v IS
    'Ocorrências operacionais com classificação de gravidade derivada, sem dados pessoais.';

CREATE OR REPLACE VIEW analytics_flag_intervals_v AS
SELECT f.id,
       f.beach_id,
       f.sector_id,
       f.flag,
       f.created_at,
       COALESCE(f.closed_at, f.valid_until) AS ends_at
  FROM flag_updates f;

COMMENT ON VIEW analytics_flag_intervals_v IS
    'Intervalos de sinalização com término efetivo (fechamento manual ou validade).';

CREATE OR REPLACE VIEW analytics_shift_coverage_v AS
SELECT s.id,
       s.user_id,
       s.started_at,
       s.ended_at,
       s.last_seen_at,
       COALESCE(s.beach_id, p.beach_id, geo.beach_id) AS beach_id
  FROM shift_sessions s
  LEFT JOIN lifeguard_posts p ON p.id = s.post_id
  LEFT JOIN mobile_bases m ON m.id = s.mobile_base_id
  LEFT JOIN LATERAL (
      SELECT b.id AS beach_id
        FROM beaches b
       WHERE COALESCE(s.beach_id, p.beach_id) IS NULL
         AND COALESCE(s.last_position, m.location) IS NOT NULL
         AND b.active
         AND ST_Contains(b.boundary, CAST(COALESCE(s.last_position, m.location) AS geometry))
       ORDER BY b.id
       LIMIT 1
  ) geo ON TRUE;

COMMENT ON VIEW analytics_shift_coverage_v IS
    'Plantões com a área de banho resolvida (explícita, pelo posto/base ou por contenção espacial).';

-- ============================================================================
-- Materialized view: agregado horário UTC por praia (SOS + ocorrências)
-- ============================================================================

CREATE MATERIALIZED VIEW analytics_hourly_mv AS
WITH sos AS (
    SELECT date_trunc('hour', created_at AT TIME ZONE 'UTC') AT TIME ZONE 'UTC' AS bucket_hour,
           beach_id,
           COUNT(*)::bigint AS sos_total,
           COUNT(*) FILTER (WHERE acknowledged_at IS NOT NULL)::bigint AS sos_acked,
           COUNT(*) FILTER (WHERE escalated)::bigint AS sos_escalated,
           COUNT(*) FILTER (WHERE unacked)::bigint AS sos_unacked,
           COALESCE(SUM(ack_seconds), 0.0) AS sos_ack_seconds_sum,
           COUNT(ack_seconds)::bigint AS sos_ack_count
      FROM analytics_sos_calls_v
     GROUP BY 1, 2
),
occ AS (
    SELECT date_trunc('hour', occurred_at AT TIME ZONE 'UTC') AT TIME ZONE 'UTC' AS bucket_hour,
           beach_id,
           COUNT(*)::bigint AS occurrences_total,
           COUNT(*) FILTER (WHERE severe)::bigint AS occurrences_severe
      FROM analytics_occurrences_v
     GROUP BY 1, 2
),
combined AS (
    SELECT COALESCE(s.bucket_hour, o.bucket_hour) AS bucket_hour,
           COALESCE(s.beach_id, o.beach_id) AS beach_id,
           COALESCE(s.sos_total, 0)::bigint AS sos_total,
           COALESCE(s.sos_acked, 0)::bigint AS sos_acked,
           COALESCE(s.sos_escalated, 0)::bigint AS sos_escalated,
           COALESCE(s.sos_unacked, 0)::bigint AS sos_unacked,
           COALESCE(s.sos_ack_seconds_sum, 0.0) AS sos_ack_seconds_sum,
           COALESCE(s.sos_ack_count, 0)::bigint AS sos_ack_count,
           COALESCE(o.occurrences_total, 0)::bigint AS occurrences_total,
           COALESCE(o.occurrences_severe, 0)::bigint AS occurrences_severe
      FROM sos s
      FULL OUTER JOIN occ o
        ON s.bucket_hour = o.bucket_hour
       AND s.beach_id IS NOT DISTINCT FROM o.beach_id
)
SELECT bucket_hour,
       beach_id,
       COALESCE(beach_id, '00000000-0000-0000-0000-000000000000'::uuid) AS beach_key,
       sos_total,
       sos_acked,
       sos_escalated,
       sos_unacked,
       sos_ack_seconds_sum,
       sos_ack_count,
       occurrences_total,
       occurrences_severe
  FROM combined;

COMMENT ON MATERIALIZED VIEW analytics_hourly_mv IS
    'Rollup horário (UTC) por praia de SOS e ocorrências para leituras de longo período e consolidado diário dos relatórios; atualizado por job com REFRESH CONCURRENTLY.';

CREATE UNIQUE INDEX uq_analytics_hourly_mv
    ON analytics_hourly_mv (bucket_hour, beach_key);

CREATE INDEX idx_analytics_hourly_mv_beach
    ON analytics_hourly_mv (beach_id, bucket_hour DESC);

REFRESH MATERIALIZED VIEW analytics_hourly_mv;
