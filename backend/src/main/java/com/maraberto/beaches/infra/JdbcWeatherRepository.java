package com.maraberto.beaches.infra;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maraberto.beaches.api.BeachWeatherResponse;
import com.maraberto.beaches.api.WeatherProviderType;
import com.maraberto.beaches.application.WeatherRepositoryPort;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Repositório JDBC da configuração de clima (TI) e cache compartilhado por praia. */
@Repository
class JdbcWeatherRepository implements WeatherRepositoryPort {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    JdbcWeatherRepository(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public StoredConfig loadConfig() {
        return jdbc.queryForObject(
                """
                SELECT enabled, provider, encrypted_api_key, cache_ttl_minutes,
                       daily_limit, daily_calls_count, quota_date, updated_at
                FROM weather_integration_config
                WHERE id = 1
                """,
                (rs, rowNum) -> new StoredConfig(
                        rs.getBoolean("enabled"),
                        WeatherProviderType.valueOf(rs.getString("provider")),
                        rs.getString("encrypted_api_key"),
                        rs.getInt("cache_ttl_minutes"),
                        rs.getInt("daily_limit"),
                        rs.getInt("daily_calls_count"),
                        rs.getDate("quota_date").toLocalDate(),
                        rs.getTimestamp("updated_at").toInstant()));
    }

    @Override
    public StoredConfig saveConfig(
            boolean enabled,
            WeatherProviderType provider,
            String encryptedApiKey,
            int cacheTtlMinutes,
            int dailyLimit,
            UUID updatedBy) {
        jdbc.update(
                """
                UPDATE weather_integration_config
                SET enabled = ?,
                    provider = ?,
                    encrypted_api_key = ?,
                    cache_ttl_minutes = ?,
                    daily_limit = ?,
                    updated_at = NOW(),
                    updated_by = ?
                WHERE id = 1
                """,
                enabled,
                provider.name(),
                encryptedApiKey,
                cacheTtlMinutes,
                dailyLimit,
                updatedBy);
        return loadConfig();
    }

    @Override
    public Optional<BeachPoint> findBeachPoint(UUID beachId) {
        var rows = jdbc.query(
                """
                SELECT ST_Y(ST_PointOnSurface(boundary)) AS lat,
                       ST_X(ST_PointOnSurface(boundary)) AS lon
                FROM beaches
                WHERE id = ?
                """,
                (rs, rowNum) -> new BeachPoint(rs.getDouble("lat"), rs.getDouble("lon")),
                beachId);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<CachedWeather> findCached(UUID beachId) {
        var rows = jdbc.query(
                """
                SELECT beach_id, provider, payload_json, fetched_at, expires_at
                FROM weather_cache
                WHERE beach_id = ?
                """,
                (rs, rowNum) -> {
                    try {
                        BeachWeatherResponse payload = objectMapper.readValue(
                                rs.getString("payload_json"), BeachWeatherResponse.class);
                        return new CachedWeather(
                                UUID.fromString(rs.getString("beach_id")),
                                WeatherProviderType.valueOf(rs.getString("provider")),
                                payload,
                                rs.getTimestamp("fetched_at").toInstant(),
                                rs.getTimestamp("expires_at").toInstant());
                    } catch (JsonProcessingException ex) {
                        throw new IllegalStateException("Falha ao ler payload de cache climático", ex);
                    }
                },
                beachId);
        return rows.stream().findFirst();
    }

    @Override
    public void saveCached(
            UUID beachId,
            WeatherProviderType provider,
            BeachWeatherResponse response,
            Instant fetchedAt,
            Instant expiresAt) {
        try {
            String json = objectMapper.writeValueAsString(response);
            jdbc.update(
                    """
                    INSERT INTO weather_cache (beach_id, provider, payload_json, fetched_at, expires_at)
                    VALUES (?, ?, ?::jsonb, ?, ?)
                    ON CONFLICT (beach_id) DO UPDATE
                    SET provider = EXCLUDED.provider,
                        payload_json = EXCLUDED.payload_json,
                        fetched_at = EXCLUDED.fetched_at,
                        expires_at = EXCLUDED.expires_at
                    """,
                    beachId,
                    provider.name(),
                    json,
                    Timestamp.from(fetchedAt),
                    Timestamp.from(expiresAt));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Falha ao serializar cache climático", ex);
        }
    }

    @Override
    public boolean tryConsumeDailyQuota(LocalDate today, int dailyLimit) {
        Date sqlDate = Date.valueOf(today);
        int updated = jdbc.update(
                """
                UPDATE weather_integration_config
                SET daily_calls_count = CASE
                        WHEN quota_date < ? THEN 1
                        ELSE daily_calls_count + 1
                    END,
                    quota_date = ?
                WHERE id = 1
                  AND (quota_date < ? OR daily_calls_count < ?)
                """,
                sqlDate,
                sqlDate,
                sqlDate,
                dailyLimit);
        return updated > 0;
    }
}
