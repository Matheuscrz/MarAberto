-- Cache diário da tábua de marés por área de banho (RF03 / Tábua de Maré API).
CREATE TABLE tide_cache (
    beach_id      UUID PRIMARY KEY REFERENCES beaches (id) ON DELETE CASCADE,
    harbor_name   VARCHAR(180),
    payload_json  JSONB NOT NULL,
    fetched_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at    TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_tide_cache_expires ON tide_cache (expires_at);
