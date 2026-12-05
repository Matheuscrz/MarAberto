-- V35: Pré-cálculo de área geodésica (area_sqm) via trigger + tabela de chaves de idempotência.
-- 1) Elimina recálculo de ST_Area(...::geography) em toda leitura pública de ocupação.
-- 2) Suporta idempotência nativa por cabeçalho Idempotency-Key em escritas de campo.

ALTER TABLE beaches
    ADD COLUMN IF NOT EXISTS area_sqm DOUBLE PRECISION NOT NULL DEFAULT 0;

ALTER TABLE beach_sectors
    ADD COLUMN IF NOT EXISTS area_sqm DOUBLE PRECISION NOT NULL DEFAULT 0;

UPDATE beaches
   SET area_sqm = COALESCE(ST_Area(boundary::geography), 0)
 WHERE boundary IS NOT NULL;

UPDATE beach_sectors
   SET area_sqm = COALESCE(ST_Area(geometry::geography), 0)
 WHERE geometry IS NOT NULL;

CREATE OR REPLACE FUNCTION fn_beaches_compute_area_sqm()
RETURNS TRIGGER AS $$
BEGIN
    NEW.area_sqm := COALESCE(ST_Area(NEW.boundary::geography), 0);
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_beaches_area_sqm ON beaches;
CREATE TRIGGER trg_beaches_area_sqm
    BEFORE INSERT OR UPDATE OF boundary ON beaches
    FOR EACH ROW
    EXECUTE FUNCTION fn_beaches_compute_area_sqm();

CREATE OR REPLACE FUNCTION fn_beach_sectors_compute_area_sqm()
RETURNS TRIGGER AS $$
BEGIN
    NEW.area_sqm := COALESCE(ST_Area(NEW.geometry::geography), 0);
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_beach_sectors_area_sqm ON beach_sectors;
CREATE TRIGGER trg_beach_sectors_area_sqm
    BEFORE INSERT OR UPDATE OF geometry ON beach_sectors
    FOR EACH ROW
    EXECUTE FUNCTION fn_beach_sectors_compute_area_sqm();

CREATE TABLE IF NOT EXISTS idempotency_keys (
    key_hash      VARCHAR(64)  NOT NULL,
    actor_id      VARCHAR(64)  NOT NULL,
    method        VARCHAR(10)  NOT NULL,
    path          VARCHAR(200) NOT NULL,
    status_code   SMALLINT     NOT NULL,
    content_type  VARCHAR(120),
    response_body TEXT         NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    expires_at    TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (key_hash, actor_id, method, path)
);

CREATE INDEX IF NOT EXISTS idx_idempotency_keys_expires_at
    ON idempotency_keys (expires_at);
