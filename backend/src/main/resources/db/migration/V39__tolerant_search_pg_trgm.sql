-- Busca tolerante a acentuação e erros de digitação (ADR-014, RF37).
-- Instala pg_trgm + unaccent, cria projeção search_documents para praias e
-- setores, e índices GIN trigram para busca em ocorrências (campos não-PII).

CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE EXTENSION IF NOT EXISTS unaccent;

-- Wrapper IMMUTABLE para permitir uso de unaccent() em índices de expressão GIN.
CREATE OR REPLACE FUNCTION maraberto_unaccent(input text)
RETURNS text
LANGUAGE sql
IMMUTABLE
PARALLEL SAFE
STRICT
AS $$
    SELECT public.unaccent('public.unaccent', input);
$$;

CREATE TABLE search_documents (
    kind          VARCHAR(20) NOT NULL,
    ref_id        UUID NOT NULL,
    beach_id      UUID NOT NULL REFERENCES beaches (id) ON DELETE CASCADE,
    sector_id     UUID REFERENCES beach_sectors (id) ON DELETE CASCADE,
    title         TEXT NOT NULL,
    subtitle      TEXT NOT NULL DEFAULT '',
    title_norm    TEXT NOT NULL,
    aliases_norm  TEXT NOT NULL DEFAULT '',
    beach_kind    VARCHAR(20) NOT NULL,
    municipality  VARCHAR(120) NOT NULL DEFAULT '',
    state_code    CHAR(2) NOT NULL DEFAULT '',
    centroid_lat  DOUBLE PRECISION NOT NULL,
    centroid_lon  DOUBLE PRECISION NOT NULL,
    location      GEOGRAPHY(Point, 4326) NOT NULL,
    active        BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (kind, ref_id),
    CONSTRAINT chk_search_documents_kind CHECK (kind IN ('BEACH', 'SECTOR'))
);

CREATE INDEX idx_search_docs_title_trgm
    ON search_documents USING GIN (title_norm gin_trgm_ops)
    WHERE active;

CREATE INDEX idx_search_docs_aliases_trgm
    ON search_documents USING GIN (aliases_norm gin_trgm_ops)
    WHERE active;

CREATE INDEX idx_search_docs_location
    ON search_documents USING GIST (location)
    WHERE active;

-- Backfill inicial para áreas e setores já importados.
INSERT INTO search_documents (
    kind, ref_id, beach_id, sector_id, title, subtitle,
    title_norm, aliases_norm, beach_kind, municipality, state_code,
    centroid_lat, centroid_lon, location, active, updated_at
)
SELECT 'BEACH',
       b.id,
       b.id,
       NULL::uuid,
       b.name,
       CASE
           WHEN NULLIF(btrim(b.municipality), '') IS NOT NULL
               THEN btrim(b.municipality) || ' · ' || b.state_code
           ELSE b.state_code
       END,
       btrim(regexp_replace(maraberto_unaccent(lower(b.name)), '\s+', ' ', 'g')),
       btrim(regexp_replace(maraberto_unaccent(lower(
           coalesce(b.municipality, '') || ' ' || coalesce(b.state_code, '')
       )), '\s+', ' ', 'g')),
       b.kind,
       coalesce(b.municipality, ''),
       b.state_code,
       ST_Y(ST_Centroid(b.boundary)),
       ST_X(ST_Centroid(b.boundary)),
       ST_Centroid(b.boundary)::geography,
       b.active,
       NOW()
  FROM beaches b
UNION ALL
SELECT 'SECTOR',
       s.id,
       b.id,
       s.id,
       COALESCE(NULLIF(btrim(s.name), ''), 'Setor ' || s.display_order),
       b.name || CASE
           WHEN NULLIF(btrim(b.municipality), '') IS NOT NULL
               THEN ' · ' || btrim(b.municipality)
           ELSE ''
       END,
       btrim(regexp_replace(maraberto_unaccent(lower(
           COALESCE(NULLIF(btrim(s.name), ''), 'Setor ' || s.display_order)
       )), '\s+', ' ', 'g')),
       btrim(regexp_replace(maraberto_unaccent(lower(
           b.name || ' ' || coalesce(b.municipality, '') || ' ' || coalesce(b.state_code, '')
       )), '\s+', ' ', 'g')),
       b.kind,
       coalesce(b.municipality, ''),
       b.state_code,
       ST_Y(ST_Centroid(s.geometry)),
       ST_X(ST_Centroid(s.geometry)),
       ST_Centroid(s.geometry)::geography,
       (b.active AND s.active),
       NOW()
  FROM beach_sectors s
  JOIN beaches b ON b.id = s.beach_id;

-- Índices GIN trigram para busca tolerante em ocorrências (campos não-PII).
CREATE INDEX idx_beaches_name_unaccent_trgm
    ON beaches USING GIN (maraberto_unaccent(lower(name)) gin_trgm_ops);

CREATE INDEX idx_beach_sectors_name_unaccent_trgm
    ON beach_sectors USING GIN (maraberto_unaccent(lower(name)) gin_trgm_ops);

CREATE INDEX idx_lifeguard_posts_name_unaccent_trgm
    ON lifeguard_posts USING GIN (maraberto_unaccent(lower(name)) gin_trgm_ops);

CREATE INDEX idx_occurrences_ref_unaccent_trgm
    ON occurrences USING GIN (maraberto_unaccent(lower(coalesce(reference_text, ''))) gin_trgm_ops);

CREATE INDEX idx_occurrences_ciosp_trgm
    ON occurrences USING GIN (lower(coalesce(ciosp_protocol, '')) gin_trgm_ops);

CREATE INDEX idx_occurrences_ext_proto_trgm
    ON occurrences USING GIN (lower(coalesce(external_protocol, '')) gin_trgm_ops);
