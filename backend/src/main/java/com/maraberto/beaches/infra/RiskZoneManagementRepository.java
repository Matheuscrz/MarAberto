package com.maraberto.beaches.infra;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maraberto.beaches.api.RiskZoneView;
import com.maraberto.beaches.domain.RiskPersistence;
import com.maraberto.beaches.domain.RiskType;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.io.ByteOrderValues;
import org.locationtech.jts.io.WKBWriter;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Persistência e consulta administrativa de zonas de risco.
 *
 * <p>Diferente da consulta pública ({@link PublicRiskZoneRepository}), traz
 * zonas inativas e vencidas para que coordenação e guarda-vidas possam
 * reativar, confirmar em campo, editar ou remover.
 */
@Repository
public class RiskZoneManagementRepository {

    private static final WKBWriter WKB = new WKBWriter(2, ByteOrderValues.LITTLE_ENDIAN, false);

    private static final String BASE_SELECT = """
            SELECT z.id,
                   z.beach_id,
                   b.name AS beach_name,
                   z.name,
                   z.risk_type,
                   z.persistence,
                   z.description,
                   z.valid_from,
                   z.valid_until,
                   z.last_confirmed_at,
                   z.active,
                   ST_AsGeoJSON(z.geometry, 6) AS geojson
              FROM critical_zones z
              JOIN beaches b ON b.id = z.beach_id
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public RiskZoneManagementRepository(
            NamedParameterJdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public List<RiskZoneView> findAll(UUID beachId) {
        StringBuilder sql = new StringBuilder(BASE_SELECT);
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (beachId != null) {
            sql.append(" WHERE z.beach_id = :beachId");
            params.addValue("beachId", beachId);
        }
        sql.append(" ORDER BY z.active DESC, b.name, z.name, z.id");
        return jdbc.query(sql.toString(), params, (rs, rowNum) -> mapRow(rs));
    }

    public Optional<RiskZoneView> findById(UUID id) {
        List<RiskZoneView> rows = jdbc.query(
                BASE_SELECT + " WHERE z.id = :id",
                new MapSqlParameterSource("id", id),
                (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    public boolean activeBeachExists(UUID beachId) {
        Boolean exists = jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM beaches WHERE id = :id AND active)",
                new MapSqlParameterSource("id", beachId),
                Boolean.class);
        return Boolean.TRUE.equals(exists);
    }

    public boolean isBeachInScope(UUID userId, UUID beachId) {
        Boolean allowed = jdbc.queryForObject("""
                SELECT NOT EXISTS (
                    SELECT 1 FROM user_beach_scopes WHERE user_id = :userId
                ) OR EXISTS (
                    SELECT 1 FROM user_beach_scopes
                     WHERE user_id = :userId AND beach_id = :beachId
                )
                """, new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("beachId", beachId), Boolean.class);
        return Boolean.TRUE.equals(allowed);
    }

    public boolean hasOpenShift(UUID userId) {
        Boolean open = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM shift_sessions
                     WHERE user_id = :userId AND ended_at IS NULL
                )
                """, new MapSqlParameterSource("userId", userId), Boolean.class);
        return Boolean.TRUE.equals(open);
    }

    public UUID insert(
            UUID beachId,
            String name,
            RiskType riskType,
            String description,
            RiskPersistence persistence,
            Instant validUntil,
            Polygon polygon) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("beachId", beachId)
                .addValue("name", name)
                .addValue("riskType", riskType.name())
                .addValue("description", description)
                .addValue("persistence", persistence.name())
                .addValue("validUntil", validUntil == null ? null : Timestamp.from(validUntil))
                .addValue("wkb", WKB.write(polygon));
        return jdbc.queryForObject("""
                INSERT INTO critical_zones
                    (beach_id, name, risk_type, description, persistence,
                     valid_from, valid_until, last_confirmed_at, geometry, active,
                     created_at, updated_at)
                VALUES
                    (:beachId, :name, :riskType, :description, :persistence,
                     NOW(), :validUntil, NOW(), ST_GeomFromWKB(:wkb, 4326), TRUE,
                     NOW(), NOW())
                RETURNING id
                """, params, UUID.class);
    }

    public int update(
            UUID id,
            UUID beachId,
            String name,
            RiskType riskType,
            String description,
            RiskPersistence persistence,
            Instant validUntil,
            Polygon polygon) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("beachId", beachId)
                .addValue("name", name)
                .addValue("riskType", riskType.name())
                .addValue("description", description)
                .addValue("persistence", persistence.name())
                .addValue("validUntil", validUntil == null ? null : Timestamp.from(validUntil))
                .addValue("wkb", WKB.write(polygon));
        return jdbc.update("""
                UPDATE critical_zones
                   SET beach_id = :beachId,
                       name = :name,
                       risk_type = :riskType,
                       description = :description,
                       persistence = :persistence,
                       valid_until = :validUntil,
                       geometry = ST_GeomFromWKB(:wkb, 4326),
                       updated_at = NOW()
                 WHERE id = :id
                """, params);
    }

    public int setActive(UUID id, boolean active) {
        return jdbc.update("""
                UPDATE critical_zones
                   SET active = :active,
                       updated_at = NOW()
                 WHERE id = :id
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("active", active));
    }

    public int confirm(UUID id) {
        return jdbc.update("""
                UPDATE critical_zones
                   SET last_confirmed_at = NOW(),
                       updated_at = NOW()
                 WHERE id = :id
                """, new MapSqlParameterSource("id", id));
    }

    public int delete(UUID id) {
        return jdbc.update(
                "DELETE FROM critical_zones WHERE id = :id",
                new MapSqlParameterSource("id", id));
    }

    private RiskZoneView mapRow(ResultSet rs) throws SQLException {
        RiskType riskType = RiskType.valueOf(rs.getString("risk_type"));
        RiskPersistence persistence = RiskPersistence.valueOf(rs.getString("persistence"));
        return new RiskZoneView(
                rs.getObject("id", UUID.class),
                rs.getObject("beach_id", UUID.class),
                rs.getString("beach_name"),
                rs.getString("name"),
                riskType,
                persistence,
                rs.getString("description"),
                riskType.color(),
                instant(rs, "valid_from"),
                instant(rs, "valid_until"),
                instant(rs, "last_confirmed_at"),
                rs.getBoolean("active"),
                parseGeometry(rs.getString("geojson")));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp ts = rs.getTimestamp(column);
        return ts == null ? null : ts.toInstant();
    }

    private JsonNode parseGeometry(String geojson) {
        try {
            return objectMapper.readTree(geojson);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Geometria GeoJSON inválida em critical_zones", exception);
        }
    }
}
