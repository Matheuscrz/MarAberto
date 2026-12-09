-- V40: suporte analítico operacional (issue #97, RF16, RNF15).
--
-- 1) Tabela `occupancy_hourly_rollups`: consolida curvas históricas de lotação
--    de forma 100% anônima (sem token, sem coordenada e respeitando k-anonimato),
--    preservando série temporal mesmo após o expurgo de 24 h de
--    `occupancy_samples` e `occupancy_field_observations`.
-- 2) Índices analíticos direcionados para evitar sequential scans em consultas
--    por período na central de coordenação, mantendo o caminho crítico do SOS
--    isolado.

CREATE TABLE occupancy_hourly_rollups (
    id           BIGSERIAL PRIMARY KEY,
    beach_id     UUID NOT NULL REFERENCES beaches (id) ON DELETE CASCADE,
    sector_id    UUID REFERENCES beach_sectors (id) ON DELETE CASCADE,
    bucket_hour  TIMESTAMPTZ NOT NULL,
    sample_count INTEGER NOT NULL DEFAULT 0,
    level        VARCHAR(24) NOT NULL,
    source       VARCHAR(24) NOT NULL,
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_occupancy_rollup_sample_count CHECK (sample_count >= 0),
    CONSTRAINT ck_occupancy_rollup_level CHECK (
        level IN ('INSUFFICIENT_DATA', 'LOW', 'MODERATE', 'HIGH', 'EXTREME')
    ),
    CONSTRAINT ck_occupancy_rollup_source CHECK (
        source IN ('ANONYMOUS_SAMPLES', 'FIELD_OBSERVATION', 'HYBRID')
    )
);

COMMENT ON TABLE occupancy_hourly_rollups IS
    'Rollup horário anônimo de ocupação por área/setor para curvas históricas de analytics (sem token, sem coordenada, k-anonimato preservado).';

CREATE UNIQUE INDEX uq_occupancy_hourly_rollups_scope
    ON occupancy_hourly_rollups (
        beach_id,
        COALESCE(sector_id, '00000000-0000-0000-0000-000000000000'::uuid),
        bucket_hour
    );

CREATE INDEX idx_occupancy_hourly_rollups_beach_hour
    ON occupancy_hourly_rollups (beach_id, bucket_hour DESC)
    WHERE sector_id IS NULL;

CREATE INDEX idx_occupancy_hourly_rollups_sector_hour
    ON occupancy_hourly_rollups (beach_id, sector_id, bucket_hour DESC)
    WHERE sector_id IS NOT NULL;

-- Índices analíticos por janela temporal (somente leitura no módulo analytics).
CREATE INDEX idx_emergency_calls_analytics_period
    ON emergency_calls (created_at DESC)
    INCLUDE (status, acknowledged_at, resolved_at, escalation_step)
    WHERE synthetic = FALSE;

CREATE INDEX idx_occurrences_analytics_period
    ON occurrences (occurred_at DESC, beach_id)
    INCLUDE (beach_sector_id, nature, outcome_type, origin, status, ciosp_status);

CREATE INDEX idx_shift_sessions_analytics_period
    ON shift_sessions (started_at, ended_at)
    INCLUDE (post_id, mobile_base_id, beach_id, user_id);

CREATE INDEX idx_flag_updates_analytics_period
    ON flag_updates (beach_id, created_at DESC)
    INCLUDE (sector_id, flag, valid_until, closed_at);

CREATE INDEX idx_unmapped_signals_analytics_period
    ON unmapped_signals (created_at DESC);
