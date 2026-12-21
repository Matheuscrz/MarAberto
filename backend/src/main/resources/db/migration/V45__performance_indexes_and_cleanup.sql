-- V45: Índices parciais e funcionais identificados na auditoria de performance v1.4.0.
-- Elimina Seq Scans a cada 10s nas métricas de outbox, acelera expurgos periódicos,
-- consultas analíticas por período (shift_sessions / flag_updates) e busca trigram em mobile_bases.

CREATE INDEX IF NOT EXISTS idx_emergency_outbox_failed
    ON emergency_outbox_events (occurred_at)
    WHERE status = 'FAILED';

CREATE INDEX IF NOT EXISTS idx_emergency_outbox_published
    ON emergency_outbox_events (published_at)
    WHERE status = 'PUBLISHED' AND published_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_emergency_outbox_aggregate
    ON emergency_outbox_events (aggregate_id);

CREATE INDEX IF NOT EXISTS idx_identity_outbox_failed
    ON identity_outbox_events (occurred_at)
    WHERE status = 'FAILED';

CREATE INDEX IF NOT EXISTS idx_identity_outbox_published
    ON identity_outbox_events (published_at)
    WHERE status = 'PUBLISHED' AND published_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_emergency_calls_synthetic_created
    ON emergency_calls (created_at)
    WHERE synthetic = TRUE;

CREATE INDEX IF NOT EXISTS idx_auth_sessions_expires_at
    ON auth_sessions (expires_at);

CREATE INDEX IF NOT EXISTS idx_auth_sessions_revoked_at
    ON auth_sessions (revoked_at)
    WHERE revoked_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_mfa_trusted_devices_expires_at
    ON mfa_trusted_devices (expires_at);

CREATE INDEX IF NOT EXISTS idx_mfa_trusted_devices_revoked_at
    ON mfa_trusted_devices (revoked_at)
    WHERE revoked_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_shift_sessions_ended_at
    ON shift_sessions (ended_at DESC)
    WHERE ended_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_flag_updates_beach_ends_at
    ON flag_updates (beach_id, COALESCE(closed_at, valid_until) DESC);

CREATE INDEX IF NOT EXISTS idx_mobile_bases_name_trgm
    ON mobile_bases USING GIN (maraberto_unaccent(lower(name)) gin_trgm_ops);
