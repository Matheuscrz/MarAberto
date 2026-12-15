package com.maraberto.beaches.infra;

import com.maraberto.beaches.api.BeachGeoInfo;
import com.maraberto.beaches.api.BeachLocationLookup;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcBeachLocationLookup implements BeachLocationLookup {

    private final JdbcTemplate jdbc;

    JdbcBeachLocationLookup(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<BeachGeoInfo> findGeoInfo(UUID beachId) {
        var rows = jdbc.query(
                """
                SELECT id,
                       state_code,
                       ST_Y(ST_PointOnSurface(boundary)) AS lat,
                       ST_X(ST_PointOnSurface(boundary)) AS lon
                FROM beaches
                WHERE id = ?
                """,
                (rs, rowNum) -> new BeachGeoInfo(
                        UUID.fromString(rs.getString("id")),
                        rs.getString("state_code"),
                        rs.getDouble("lat"),
                        rs.getDouble("lon")),
                beachId);
        return rows.stream().findFirst();
    }
}
