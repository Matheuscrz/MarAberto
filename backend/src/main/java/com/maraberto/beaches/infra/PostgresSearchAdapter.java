package com.maraberto.beaches.infra;

import com.maraberto.beaches.api.PublicSearchHit;
import com.maraberto.beaches.api.SearchResultKind;
import com.maraberto.beaches.application.SearchPort;
import com.maraberto.beaches.domain.BeachKind;
import com.maraberto.shared.text.TextNormalizer;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Adaptador PostgreSQL ({@code pg_trgm} + {@code unaccent}) para {@link SearchPort} (ADR-014).
 */
@Repository
public class PostgresSearchAdapter implements SearchPort {

    private static final int DEFAULT_LIMIT = 8;
    private static final int MAX_LIMIT = 20;
    private static final int MIN_TRIGRAM_LENGTH = 3;
    private static final String WORD_SIMILARITY_THRESHOLD = "0.35";

    private final NamedParameterJdbcTemplate jdbc;

    public PostgresSearchAdapter(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public List<PublicSearchHit> searchPublic(String query, Double latitude, Double longitude, int limit) {
        String normalized = TextNormalizer.normalize(query);
        if (normalized.isEmpty()) {
            return List.of();
        }
        int clampedLimit = Math.clamp(limit <= 0 ? DEFAULT_LIMIT : limit, 1, MAX_LIMIT);
        boolean hasPoint = hasValidCoordinates(latitude, longitude);
        String escaped = escapeLike(normalized);
        String prefix = escaped + "%";
        String contains = "%" + escaped + "%";

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("q", normalized, Types.VARCHAR)
                .addValue("prefix", prefix, Types.VARCHAR)
                .addValue("contains", contains, Types.VARCHAR)
                .addValue("hasPoint", hasPoint, Types.BOOLEAN)
                .addValue("lat", hasPoint ? latitude : 0.0, Types.DOUBLE)
                .addValue("lon", hasPoint ? longitude : 0.0, Types.DOUBLE)
                .addValue("limit", clampedLimit, Types.INTEGER);

        if (normalized.length() < MIN_TRIGRAM_LENGTH) {
            return jdbc.query(PREFIX_SEARCH_SQL, params, PostgresSearchAdapter::mapRow);
        }

        jdbc.getJdbcTemplate().queryForObject(
                "SELECT set_config('pg_trgm.word_similarity_threshold', ?, true)",
                String.class,
                WORD_SIMILARITY_THRESHOLD);

        return jdbc.query(TRIGRAM_SEARCH_SQL, params, PostgresSearchAdapter::mapRow);
    }

    private static boolean hasValidCoordinates(Double latitude, Double longitude) {
        return latitude != null
                && longitude != null
                && Double.isFinite(latitude)
                && Double.isFinite(longitude)
                && latitude >= -90.0
                && latitude <= 90.0
                && longitude >= -180.0
                && longitude <= 180.0;
    }

    private static String escapeLike(String value) {
        return value
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    private static PublicSearchHit mapRow(ResultSet rs, int rowNum) throws SQLException {
        Double distanceObj = rs.getObject("distance_m", Double.class);
        Long distanceMeters = distanceObj == null ? null : Math.round(distanceObj);
        return new PublicSearchHit(
                SearchResultKind.valueOf(rs.getString("kind")),
                rs.getObject("beach_id", UUID.class),
                rs.getObject("sector_id", UUID.class),
                rs.getString("title"),
                rs.getString("subtitle"),
                BeachKind.valueOf(rs.getString("beach_kind")),
                rs.getString("municipality"),
                rs.getString("state_code"),
                rs.getDouble("centroid_lat"),
                rs.getDouble("centroid_lon"),
                distanceMeters,
                rs.getDouble("score"));
    }

    private static final String DISTANCE_EXPR = """
            CASE
                WHEN :hasPoint THEN ST_Distance(
                    d.location,
                    ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography
                )
                ELSE NULL
            END AS distance_m
            """;

    private static final String PREFIX_SEARCH_SQL = """
            SELECT d.kind,
                   d.beach_id,
                   d.sector_id,
                   d.title,
                   d.subtitle,
                   d.beach_kind,
                   d.municipality,
                   d.state_code,
                   d.centroid_lat,
                   d.centroid_lon,
                   """ + DISTANCE_EXPR + """
                   ,
                   CASE
                       WHEN d.title_norm LIKE :prefix ESCAPE '\\' THEN 1.0
                       WHEN d.title_norm LIKE :contains ESCAPE '\\' THEN 0.85
                       ELSE 0.7
                   END AS score
              FROM search_documents d
             WHERE d.active
               AND (
                   d.title_norm LIKE :contains ESCAPE '\\'
                   OR d.aliases_norm LIKE :contains ESCAPE '\\'
               )
             ORDER BY score DESC,
                      CASE WHEN d.kind = 'BEACH' THEN 0 ELSE 1 END ASC,
                      distance_m ASC NULLS LAST,
                      d.title ASC
             LIMIT :limit
            """;

    private static final String TRIGRAM_SEARCH_SQL = """
            SELECT d.kind,
                   d.beach_id,
                   d.sector_id,
                   d.title,
                   d.subtitle,
                   d.beach_kind,
                   d.municipality,
                   d.state_code,
                   d.centroid_lat,
                   d.centroid_lon,
                   """ + DISTANCE_EXPR + """
                   ,
                   GREATEST(
                       CASE
                           WHEN d.title_norm = :q THEN 1.5
                           WHEN d.title_norm LIKE :prefix ESCAPE '\\' THEN 1.25
                           WHEN d.title_norm LIKE :contains ESCAPE '\\' THEN 1.1
                           ELSE 0.0
                       END,
                       word_similarity(:q, d.title_norm),
                       word_similarity(:q, d.aliases_norm) * 0.9
                   ) AS score
              FROM search_documents d
             WHERE d.active
               AND (
                   :q <% d.title_norm
                   OR :q <% d.aliases_norm
                   OR d.title_norm LIKE :contains ESCAPE '\\'
                   OR d.aliases_norm LIKE :contains ESCAPE '\\'
               )
             ORDER BY score DESC,
                      CASE WHEN d.kind = 'BEACH' THEN 0 ELSE 1 END ASC,
                      distance_m ASC NULLS LAST,
                      d.title ASC
             LIMIT :limit
            """;
}
