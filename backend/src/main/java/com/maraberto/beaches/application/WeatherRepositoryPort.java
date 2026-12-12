package com.maraberto.beaches.application;

import com.maraberto.beaches.api.BeachWeatherResponse;
import com.maraberto.beaches.api.WeatherProviderType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/** Persistência da configuração de clima (TI) e cache compartilhado por praia. */
public interface WeatherRepositoryPort {

    record StoredConfig(
            boolean enabled,
            WeatherProviderType provider,
            String encryptedApiKey,
            int cacheTtlMinutes,
            int dailyLimit,
            int dailyCallsCount,
            LocalDate quotaDate,
            Instant updatedAt) {}

    record CachedWeather(
            UUID beachId,
            WeatherProviderType provider,
            BeachWeatherResponse payload,
            Instant fetchedAt,
            Instant expiresAt) {}

    record BeachPoint(double latitude, double longitude) {}

    StoredConfig loadConfig();

    StoredConfig saveConfig(
            boolean enabled,
            WeatherProviderType provider,
            String encryptedApiKey,
            int cacheTtlMinutes,
            int dailyLimit,
            UUID updatedBy);

    Optional<BeachPoint> findBeachPoint(UUID beachId);

    Optional<CachedWeather> findCached(UUID beachId);

    void saveCached(UUID beachId, WeatherProviderType provider, BeachWeatherResponse response, Instant fetchedAt, Instant expiresAt);

    /** Incrementa o contador diário apenas se ainda estiver abaixo de {@code dailyLimit}. */
    boolean tryConsumeDailyQuota(LocalDate today, int dailyLimit);
}
