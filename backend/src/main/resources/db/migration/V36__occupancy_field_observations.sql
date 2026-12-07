-- Observações de ocupação registradas em campo por guarda-vidas ou coordenação.
-- Servem como verdade de campo imediata (TTL curto, padrão 60 min) e base futura
-- para estimar a taxa de penetração do app por área/setor.

CREATE TABLE occupancy_field_observations (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    beach_id    UUID NOT NULL REFERENCES beaches(id) ON DELETE CASCADE,
    sector_id   UUID REFERENCES beach_sectors(id) ON DELETE CASCADE,
    level       VARCHAR(16) NOT NULL CHECK (level IN ('LOW', 'MODERATE', 'HIGH', 'EXTREME')),
    recorded_by UUID NOT NULL REFERENCES operational_users(id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at  TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_occ_field_obs_beach_expires
    ON occupancy_field_observations (beach_id, expires_at DESC);

CREATE INDEX idx_occ_field_obs_sector_expires
    ON occupancy_field_observations (sector_id, expires_at DESC)
    WHERE sector_id IS NOT NULL;
