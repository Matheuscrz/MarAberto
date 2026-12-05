-- V34: Índices de performance identificados na auditoria pós-v1.1.0.
-- 1) ManagementTeamService.TEAM_SQL consulta flag_updates por (set_by, created_at)
--    para cada guarda-vidas em plantão a cada polling de 15s do /gestao.
-- 2) JdbcEligibleRespondersRepository consulta shift_sessions.last_position com
--    ST_DWithin para plantões abertos sem estrutura (ADR-028).

CREATE INDEX IF NOT EXISTS idx_flag_updates_set_by_created
    ON flag_updates (set_by, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_shift_open_last_position
    ON shift_sessions USING GIST (last_position)
    WHERE ended_at IS NULL AND last_position IS NOT NULL;
