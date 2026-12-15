package com.maraberto.tides.infra;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maraberto.tides.api.BeachTideResponse;
import com.maraberto.tides.application.TideRepositoryPort;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcTideRepository implements TideRepositoryPort {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    JdbcTideRepository(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public Optional<CachedTide> findCached(UUID beachId) {
        var rows = jdbc.query(
                """
                SELECT beach_id, payload_json, fetched_at, expires_at
                FROM tide_cache
                WHERE beach_id = ?
                """,
                (rs, rowNum) -> {
                    try {
                        BeachTideResponse payload = objectMapper.readValue(
                                rs.getString("payload_json"), BeachTideResponse.class);
                        return new CachedTide(
                                UUID.fromString(rs.getString("beach_id")),
                                payload,
                                rs.getTimestamp("fetched_at").toInstant(),
                                rs.getTimestamp("expires_at").toInstant());
                    } catch (JsonProcessingException ex) {
                        throw new IllegalStateException("Falha ao ler cache de maré", ex);
                    }
                },
                beachId);
        return rows.stream().findFirst();
    }

    @Override
    public void saveCached(
            UUID beachId,
            BeachTideResponse response,
            Instant fetchedAt,
            Instant expiresAt) {
        try {
            String json = objectMapper.writeValueAsString(response);
            jdbc.update(
                    """
                    INSERT INTO tide_cache (beach_id, harbor_name, payload_json, fetched_at, expires_at)
                    VALUES (?, ?, ?::jsonb, ?, ?)
                    ON CONFLICT (beach_id) DO UPDATE
                    SET harbor_name = EXCLUDED.harbor_name,
                        payload_json = EXCLUDED.payload_json,
                        fetched_at = EXCLUDED.fetched_at,
                        expires_at = EXCLUDED.expires_at
                    """,
                    beachId,
                    response.harborName(),
                    json,
                    Timestamp.from(fetchedAt),
                    Timestamp.from(expiresAt));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Falha ao gravar cache de maré", ex);
        }
    }
}
