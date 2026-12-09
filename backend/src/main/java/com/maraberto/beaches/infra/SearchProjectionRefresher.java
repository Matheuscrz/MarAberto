package com.maraberto.beaches.infra;

import com.maraberto.beaches.api.BathingAreaMapChanged;
import com.maraberto.beaches.api.BeachChanged;
import com.maraberto.beaches.api.SectorChanged;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Mantém {@code search_documents} sincronizada com {@code beaches} e {@code beach_sectors}.
 */
@Component
public class SearchProjectionRefresher {

    private final JdbcTemplate jdbc;

    public SearchProjectionRefresher(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @EventListener({BathingAreaMapChanged.class, BeachChanged.class, SectorChanged.class})
    public void onCatalogChanged() {
        syncAll();
    }

    public void syncAll() {
        jdbc.update("""
                DELETE FROM search_documents sd
                 WHERE sd.kind = 'BEACH'
                   AND NOT EXISTS (SELECT 1 FROM beaches b WHERE b.id = sd.ref_id)
                """);
        jdbc.update("""
                DELETE FROM search_documents sd
                 WHERE sd.kind = 'SECTOR'
                   AND NOT EXISTS (SELECT 1 FROM beach_sectors s WHERE s.id = sd.ref_id)
                """);
        jdbc.update("""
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
                       btrim(regexp_replace(maraberto_unaccent(lower(b.name)), '\\s+', ' ', 'g')),
                       btrim(regexp_replace(maraberto_unaccent(lower(
                           coalesce(b.municipality, '') || ' ' || coalesce(b.state_code, '')
                       )), '\\s+', ' ', 'g')),
                       b.kind,
                       coalesce(b.municipality, ''),
                       b.state_code,
                       ST_Y(ST_Centroid(b.boundary)),
                       ST_X(ST_Centroid(b.boundary)),
                       ST_Centroid(b.boundary)::geography,
                       b.active,
                       NOW()
                  FROM beaches b
                ON CONFLICT (kind, ref_id) DO UPDATE SET
                    beach_id     = EXCLUDED.beach_id,
                    sector_id    = EXCLUDED.sector_id,
                    title        = EXCLUDED.title,
                    subtitle     = EXCLUDED.subtitle,
                    title_norm   = EXCLUDED.title_norm,
                    aliases_norm = EXCLUDED.aliases_norm,
                    beach_kind   = EXCLUDED.beach_kind,
                    municipality = EXCLUDED.municipality,
                    state_code   = EXCLUDED.state_code,
                    centroid_lat = EXCLUDED.centroid_lat,
                    centroid_lon = EXCLUDED.centroid_lon,
                    location     = EXCLUDED.location,
                    active       = EXCLUDED.active,
                    updated_at   = NOW()
                """);
        jdbc.update("""
                INSERT INTO search_documents (
                    kind, ref_id, beach_id, sector_id, title, subtitle,
                    title_norm, aliases_norm, beach_kind, municipality, state_code,
                    centroid_lat, centroid_lon, location, active, updated_at
                )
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
                       )), '\\s+', ' ', 'g')),
                       btrim(regexp_replace(maraberto_unaccent(lower(
                           b.name || ' ' || coalesce(b.municipality, '') || ' ' || coalesce(b.state_code, '')
                       )), '\\s+', ' ', 'g')),
                       b.kind,
                       coalesce(b.municipality, ''),
                       b.state_code,
                       ST_Y(ST_Centroid(s.geometry)),
                       ST_X(ST_Centroid(s.geometry)),
                       ST_Centroid(s.geometry)::geography,
                       (b.active AND s.active),
                       NOW()
                  FROM beach_sectors s
                  JOIN beaches b ON b.id = s.beach_id
                ON CONFLICT (kind, ref_id) DO UPDATE SET
                    beach_id     = EXCLUDED.beach_id,
                    sector_id    = EXCLUDED.sector_id,
                    title        = EXCLUDED.title,
                    subtitle     = EXCLUDED.subtitle,
                    title_norm   = EXCLUDED.title_norm,
                    aliases_norm = EXCLUDED.aliases_norm,
                    beach_kind   = EXCLUDED.beach_kind,
                    municipality = EXCLUDED.municipality,
                    state_code   = EXCLUDED.state_code,
                    centroid_lat = EXCLUDED.centroid_lat,
                    centroid_lon = EXCLUDED.centroid_lon,
                    location     = EXCLUDED.location,
                    active       = EXCLUDED.active,
                    updated_at   = NOW()
                """);
    }
}
