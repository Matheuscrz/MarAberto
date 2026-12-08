-- Otimizações de banco (índices compostos/parciais/covering/GiST, remoção de
-- índices redundantes, enriquecimento da projeção materializada `beach_map_features`
-- e view operacional `open_shift_positions`).

-- ============================================================================
-- 1. Remoção de índices redundantes ou sem uso
-- ============================================================================

-- `email_bidx` e `cpf_bidx` já possuem constraints UNIQUE (índices idênticos).
DROP INDEX IF EXISTS idx_operational_users_email_bidx;
DROP INDEX IF EXISTS idx_operational_users_cpf_bidx;

-- Prefixo redundante de `idx_auth_sessions_user_last_used (user_id, last_used_at DESC)`.
DROP INDEX IF EXISTS idx_auth_sessions_user_id;

-- Substituídos por índices parciais/compostos alinhados às consultas do console e ack.
DROP INDEX IF EXISTS idx_emergency_dispatches_pending;
DROP INDEX IF EXISTS idx_emergency_dispatches_unacked;

-- ============================================================================
-- 2. Índices de Prioridade Alta (hot paths, polling 15 s, mapa público, SOS)
-- ============================================================================

-- Ficha pública da praia (`LATEST_FLAGS_SQL` com DISTINCT ON incluindo vencidas).
CREATE INDEX idx_flag_updates_beach_sector_latest
    ON flag_updates (beach_id, sector_id NULLS FIRST, created_at DESC, id DESC);

-- KNN (`boundary::geography <-> location`) na triagem de áreas não mapeadas e `ST_DWithin`.
CREATE INDEX idx_beaches_boundary_geog
    ON beaches USING GIST ((boundary::geography))
    WHERE active;

-- Observações de campo de ocupação (V36): alinha `DISTINCT ON`, `ORDER BY created_at DESC` e expurgo.
DROP INDEX IF EXISTS idx_occ_field_obs_sector_expires;
CREATE INDEX idx_occ_field_obs_beach_active
    ON occupancy_field_observations (beach_id, created_at DESC)
    INCLUDE (expires_at, level)
    WHERE sector_id IS NULL;

CREATE INDEX idx_occ_field_obs_sector_active
    ON occupancy_field_observations (beach_id, sector_id, created_at DESC)
    INCLUDE (expires_at, level)
    WHERE sector_id IS NOT NULL;

CREATE INDEX idx_occ_field_obs_expires_at
    ON occupancy_field_observations (expires_at);

-- Ocorrências e despachos filtrados por pendência (constante única para o analisador SQL).
DROP INDEX IF EXISTS idx_occ_pending;

DO $$
DECLARE
    c_pending CONSTANT text := 'PENDING';
BEGIN
    EXECUTE format(
        'CREATE INDEX idx_occ_situation_map ON occurrences (occurred_at DESC, number DESC) WHERE status IN (%L, %L) OR ciosp_status = %L',
        'OPEN', 'IN_PROGRESS', c_pending
    );
    EXECUTE format(
        'CREATE INDEX idx_occ_responder_ciosp_pending ON occurrences (responder_id) WHERE ciosp_status = %L AND status IN (%L, %L)',
        c_pending, 'OPEN', 'IN_PROGRESS'
    );
    EXECUTE format(
        'CREATE INDEX idx_emergency_dispatches_user_open ON emergency_dispatches (recipient_user_id, emergency_call_id) WHERE status IN (%L, %L)',
        c_pending, 'NOTIFIED'
    );
    EXECUTE format(
        'CREATE INDEX idx_occ_pending ON occurrences (occurred_at DESC, number DESC) WHERE ciosp_status = %L',
        c_pending
    );
END $$;

DROP INDEX IF EXISTS idx_occ_responder;
CREATE INDEX idx_occ_responder_covering
    ON occurrences (responder_id, occurred_at DESC, number DESC)
    INCLUDE (origin, status, ciosp_status);

-- Ocupação anônima: covering index para Index-Only Scan nas contagens da janela de 15 min.
DROP INDEX IF EXISTS idx_occupancy_beach_window;
CREATE INDEX idx_occupancy_beach_window_cov
    ON occupancy_samples (beach_id, created_at DESC)
    INCLUDE (sector_id, anonymous_token);

-- Despachos de SOS: lookup por (call, recipient).
CREATE INDEX idx_emergency_dispatches_call_user
    ON emergency_dispatches (emergency_call_id, recipient_user_id, created_at DESC);

-- ============================================================================
-- 3. Índices de Prioridade Média (filtros admin, keyset, reconciliação, sessões)
-- ============================================================================

CREATE INDEX idx_operational_users_role_active_seq
    ON operational_users (role, active, seq DESC);

CREATE INDEX idx_operational_users_badge_prefix
    ON operational_users (badge_number varchar_pattern_ops)
    WHERE badge_number IS NOT NULL;

CREATE INDEX idx_emergency_calls_ack_reconcile
    ON emergency_calls (acknowledged_at)
    WHERE status IN ('ACKNOWLEDGED', 'EN_ROUTE', 'ON_SCENE')
      AND acknowledged_at IS NOT NULL;

CREATE INDEX idx_emergency_calls_created_at
    ON emergency_calls (created_at DESC);

CREATE INDEX idx_auth_sessions_user_active
    ON auth_sessions (user_id, last_used_at DESC)
    WHERE revoked_at IS NULL;

DROP INDEX IF EXISTS idx_critical_zones_geometry;
CREATE INDEX idx_critical_zones_geometry
    ON critical_zones USING GIST (geometry)
    WHERE active;

-- Alinha índices legados de ocorrências com o keyset `(occurred_at DESC, number DESC)`.
DROP INDEX IF EXISTS idx_occ_post;
DROP INDEX IF EXISTS idx_occ_beach;
CREATE INDEX idx_occ_post
    ON occurrences (post_id, occurred_at DESC, number DESC);
CREATE INDEX idx_occ_beach
    ON occurrences (beach_id, occurred_at DESC, number DESC);

-- Alinha os índices da trilha de auditoria com a keyset pagination `(occurred_at DESC, id DESC)`.
DROP INDEX IF EXISTS idx_audit_log_actor;
DROP INDEX IF EXISTS idx_audit_log_action;
DROP INDEX IF EXISTS idx_audit_log_entity;
CREATE INDEX idx_audit_log_actor
    ON audit_log (actor_id, occurred_at DESC, id DESC);
CREATE INDEX idx_audit_log_action
    ON audit_log (action, occurred_at DESC, id DESC);
CREATE INDEX idx_audit_log_entity
    ON audit_log (entity_type, entity_id, occurred_at DESC, id DESC);

-- Elimina sort nas listagens de setores ativos ordenados por `display_order`.
DROP INDEX IF EXISTS idx_sector_active;
CREATE INDEX idx_sector_active
    ON beach_sectors (beach_id, display_order, id)
    WHERE active;

-- Acelera `PublicBeachRepository.mapVersion()`.
CREATE INDEX idx_import_batches_applied
    ON import_batches (imported_at DESC)
    WHERE applied;

-- Alinha listagem de assinaturas de push por usuário.
DROP INDEX IF EXISTS idx_push_subscriptions_user;
CREATE INDEX idx_push_subscriptions_user
    ON push_subscriptions (user_id, updated_at DESC);

-- ============================================================================
-- 4. Evolução da Materialized View `beach_map_features`
-- ============================================================================
-- Pré-calcula centroide, ponto interno, bounding box, contagem de setores e
-- GeoJSON simplificado na tolerância padrão (5e-5), eliminando recálculo
-- geométrico a cada requisição pública do mapa.

DROP MATERIALIZED VIEW IF EXISTS beach_map_features;

CREATE MATERIALIZED VIEW beach_map_features AS
SELECT 'AREA'::text   AS feature_kind,
       b.id           AS feature_id,
       b.id           AS beach_id,
       NULL::uuid     AS sector_id,
       b.name         AS name,
       b.kind         AS kind,
       b.municipality AS municipality,
       b.state_code   AS state_code,
       b.boundary     AS geometry,
       b.active       AS active,
       0              AS display_order,
       (SELECT count(*)::int
          FROM beach_sectors bs
         WHERE bs.beach_id = b.id
           AND bs.active) AS sector_count,
       ST_Y(ST_Centroid(b.boundary))       AS centroid_lat,
       ST_X(ST_Centroid(b.boundary))       AS centroid_lon,
       ST_Y(ST_PointOnSurface(b.boundary)) AS label_lat,
       ST_X(ST_PointOnSurface(b.boundary)) AS label_lon,
       ST_XMin(b.boundary)                 AS min_lon,
       ST_YMin(b.boundary)                 AS min_lat,
       ST_XMax(b.boundary)                 AS max_lon,
       ST_YMax(b.boundary)                 AS max_lat,
       ST_AsGeoJSON(ST_SimplifyPreserveTopology(b.boundary, 0.00005), 6) AS geojson_default
  FROM beaches b
UNION ALL
SELECT 'SECTOR'::text,
       s.id,
       s.beach_id,
       s.id,
       s.name,
       b.kind,
       b.municipality,
       b.state_code,
       s.geometry,
       s.active,
       s.display_order,
       0,
       ST_Y(ST_Centroid(s.geometry)),
       ST_X(ST_Centroid(s.geometry)),
       ST_Y(ST_PointOnSurface(s.geometry)),
       ST_X(ST_PointOnSurface(s.geometry)),
       ST_XMin(s.geometry),
       ST_YMin(s.geometry),
       ST_XMax(s.geometry),
       ST_YMax(s.geometry),
       ST_AsGeoJSON(ST_SimplifyPreserveTopology(s.geometry, 0.00005), 6)
  FROM beach_sectors s
  JOIN beaches b ON b.id = s.beach_id;

CREATE UNIQUE INDEX uq_beach_map_features
    ON beach_map_features (feature_kind, feature_id);
CREATE INDEX idx_beach_map_features_geom
    ON beach_map_features USING GIST (geometry);
CREATE INDEX idx_beach_map_features_geog
    ON beach_map_features USING GIST ((geometry::geography));
CREATE INDEX idx_beach_map_features_active
    ON beach_map_features (state_code, feature_kind)
    WHERE active;
CREATE INDEX idx_beach_map_features_beach_sectors
    ON beach_map_features (beach_id, display_order, feature_id)
    WHERE feature_kind = 'SECTOR' AND active;

REFRESH MATERIALIZED VIEW beach_map_features;

-- ============================================================================
-- 5. View operacional `open_shift_positions` (despacho e escalonamento de SOS)
-- ============================================================================
-- Centraliza os três ramos de plantão aberto (posto fixo, base móvel e plantão
-- livre sem estrutura) usados na elegibilidade de SOS (ADR-017/ADR-028).

CREATE OR REPLACE VIEW open_shift_positions AS
SELECT s.user_id,
       s.id AS shift_session_id,
       s.post_id,
       s.mobile_base_id,
       COALESCE(s.last_position, p.location) AS effective_position,
       p.coverage_radius_m,
       s.last_seen_at,
       s.last_position_at
  FROM lifeguard_posts p
  JOIN shift_sessions s ON s.post_id = p.id AND s.ended_at IS NULL
  JOIN operational_users u ON u.id = s.user_id AND u.active
 WHERE p.active
UNION ALL
SELECT s.user_id,
       s.id AS shift_session_id,
       s.post_id,
       s.mobile_base_id,
       COALESCE(s.last_position, b.location) AS effective_position,
       b.coverage_radius_m,
       s.last_seen_at,
       s.last_position_at
  FROM mobile_bases b
  JOIN shift_sessions s ON s.mobile_base_id = b.id AND s.ended_at IS NULL
  JOIN operational_users u ON u.id = s.user_id AND u.active
 WHERE b.active
UNION ALL
SELECT s.user_id,
       s.id AS shift_session_id,
       s.post_id,
       s.mobile_base_id,
       s.last_position AS effective_position,
       NULL::integer AS coverage_radius_m,
       s.last_seen_at,
       s.last_position_at
  FROM shift_sessions s
  JOIN operational_users u ON u.id = s.user_id AND u.active
 WHERE s.ended_at IS NULL
   AND s.post_id IS NULL
   AND s.mobile_base_id IS NULL
   AND s.last_position IS NOT NULL;

-- ============================================================================
-- 6. Evolução da View `station_catalog` (V22)
-- ============================================================================
-- Inclui `beach_active` e `coverage_radius_m` para centralizar também o mapa
-- público (`PublicOperationsRepository`) e os destinos de plantão (`ShiftService`).

DROP VIEW IF EXISTS station_catalog;
CREATE VIEW station_catalog AS
SELECT p.id,
       'FIXED'::text AS kind,
       p.name,
       p.beach_id,
       b.name AS beach_name,
       p.location,
       p.position_source,
       p.position_accuracy_m,
       p.position_updated_at,
       p.active,
       p.deactivated_at,
       p.status_note,
       ARRAY(
           SELECT '/api/v1/media/' || pm.media_id
             FROM lifeguard_post_media pm
            WHERE pm.post_id = p.id
            ORDER BY pm.display_order, pm.media_id
       ) AS photo_urls,
       b.active AS beach_active,
       p.coverage_radius_m
  FROM lifeguard_posts p
  JOIN beaches b ON b.id = p.beach_id
UNION ALL
SELECT m.id,
       'MOBILE'::text AS kind,
       m.name,
       NULL::uuid AS beach_id,
       NULL::text AS beach_name,
       m.location,
       m.position_source,
       m.position_accuracy_m,
       m.position_updated_at,
       m.active,
       m.deactivated_at,
       m.status_note,
       ARRAY(
           SELECT '/api/v1/media/' || mm.media_id
             FROM mobile_base_media mm
            WHERE mm.base_id = m.id
            ORDER BY mm.display_order, mm.media_id
       ) AS photo_urls,
       TRUE AS beach_active,
       m.coverage_radius_m
  FROM mobile_bases m;

-- ============================================================================
-- 7. Materialized View `public_risk_zones_mv` (mapa público de zonas críticas)
-- ============================================================================
-- Pré-calcula `ST_AsGeoJSON(z.geometry, 6)` e o join com `beaches` para zonas
-- ativas; o filtro temporal (`valid_from`/`valid_until`) continua na consulta
-- para manter vigência exata sem staleness.

DROP MATERIALIZED VIEW IF EXISTS public_risk_zones_mv;
CREATE MATERIALIZED VIEW public_risk_zones_mv AS
SELECT z.id,
       z.name,
       z.risk_type,
       z.description,
       z.persistence,
       z.valid_from,
       z.valid_until,
       z.last_confirmed_at,
       b.id AS beach_id,
       b.name AS beach_name,
       z.geometry,
       ST_AsGeoJSON(z.geometry, 6) AS geojson
  FROM critical_zones z
  JOIN beaches b ON b.id = z.beach_id AND b.active
 WHERE z.active;

CREATE UNIQUE INDEX uq_public_risk_zones_mv
    ON public_risk_zones_mv (id);
CREATE INDEX idx_public_risk_zones_mv_geom
    ON public_risk_zones_mv USING GIST (geometry);

REFRESH MATERIALIZED VIEW public_risk_zones_mv;

-- ============================================================================
-- 8. Tuning de autovacuum nas tabelas de alta rotatividade
-- ============================================================================
-- Mantém o visibility map atualizado para efetividade dos Index-Only Scans.

ALTER TABLE occupancy_samples SET (autovacuum_vacuum_scale_factor = 0.05);
ALTER TABLE shift_sessions SET (autovacuum_vacuum_scale_factor = 0.05);
ALTER TABLE emergency_outbox_events SET (autovacuum_vacuum_scale_factor = 0.05);
