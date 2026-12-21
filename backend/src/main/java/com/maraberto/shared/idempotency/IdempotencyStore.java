package com.maraberto.shared.idempotency;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Repository;

/**
 * Armazenamento persistente de chaves {@code Idempotency-Key} (V35).
 *
 * <p>Permite que clientes em rede 3G/4G instável façam retry seguro de escritas
 * de campo ({@code flags}, {@code stations}, {@code risk-zones}, {@code media})
 * sem duplicar registros nem arquivos no S3.
 */
@Repository
public class IdempotencyStore {

    private static final Duration DEFAULT_TTL = Duration.ofHours(24);

    private final NamedParameterJdbcTemplate jdbc;

    public IdempotencyStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<StoredResponse> findValid(
            String keyHash, String actorId, String method, String path) {
        List<StoredResponse> rows = jdbc.query("""
                SELECT status_code, content_type, response_body
                  FROM idempotency_keys
                 WHERE key_hash = :keyHash
                   AND actor_id = :actorId
                   AND method = :method
                   AND path = :path
                   AND expires_at > NOW()
                """,
                new MapSqlParameterSource()
                        .addValue("keyHash", keyHash)
                        .addValue("actorId", actorId)
                        .addValue("method", method)
                        .addValue("path", path),
                (rs, rowNum) -> new StoredResponse(
                        rs.getInt("status_code"),
                        rs.getString("content_type"),
                        rs.getString("response_body")));
        return rows.stream().findFirst();
    }

    public void save(
            String keyHash,
            String actorId,
            String method,
            String path,
            int statusCode,
            String contentType,
            String responseBody) {
        Instant expiresAt = Instant.now().plus(DEFAULT_TTL);
        jdbc.update("""
                INSERT INTO idempotency_keys
                    (key_hash, actor_id, method, path, status_code, content_type, response_body, expires_at)
                VALUES
                    (:keyHash, :actorId, :method, :path, :statusCode, :contentType, :responseBody, :expiresAt)
                ON CONFLICT (key_hash, actor_id, method, path) DO NOTHING
                """,
                new MapSqlParameterSource()
                        .addValue("keyHash", keyHash)
                        .addValue("actorId", actorId)
                        .addValue("method", method)
                        .addValue("path", path)
                        .addValue("statusCode", statusCode)
                        .addValue("contentType", contentType)
                        .addValue("responseBody", responseBody)
                        .addValue("expiresAt", Timestamp.from(expiresAt)));
    }

    @Scheduled(fixedDelayString = "PT1H")
    @org.springframework.transaction.annotation.Transactional
    public void purgeExpired() {
        Boolean acquired = jdbc.queryForObject(
                "SELECT pg_try_advisory_xact_lock(730105)", new MapSqlParameterSource(), Boolean.class);
        if (!Boolean.TRUE.equals(acquired)) {
            return;
        }
        jdbc.update("DELETE FROM idempotency_keys WHERE expires_at < NOW()", new MapSqlParameterSource());
    }

    public record StoredResponse(int statusCode, String contentType, String responseBody) {
    }
}
