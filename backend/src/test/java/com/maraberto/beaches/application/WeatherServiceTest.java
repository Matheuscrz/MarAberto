package com.maraberto.beaches.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.maraberto.beaches.api.AdminWeatherConfigRequest;
import com.maraberto.beaches.api.BeachWeatherResponse;
import com.maraberto.beaches.api.BeachWeatherResponse.CurrentWeather;
import com.maraberto.beaches.api.WeatherProviderType;
import com.maraberto.beaches.application.WeatherRepositoryPort.BeachPoint;
import com.maraberto.beaches.application.WeatherRepositoryPort.CachedWeather;
import com.maraberto.beaches.application.WeatherRepositoryPort.StoredConfig;
import com.maraberto.shared.security.crypto.BlindIndexer;
import com.maraberto.shared.security.crypto.FieldEncryptor;
import com.maraberto.shared.security.crypto.SensitiveDataProtector;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WeatherServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-12T12:00:00Z");
    private static final UUID BEACH_ID = UUID.randomUUID();

    private InMemoryWeatherRepo repo;
    private SensitiveDataProtector protector;
    private StubProvider provider;
    private WeatherService service;

    @BeforeEach
    void setUp() {
        byte[] key = new byte[32];
        for (int i = 0; i < key.length; i++) {
            key[i] = (byte) (i + 1);
        }
        protector = new SensitiveDataProtector(new FieldEncryptor("k1", key, Map.of()), new BlindIndexer(key));
        repo = new InMemoryWeatherRepo();
        provider = new StubProvider();
        service = new WeatherService(
                repo,
                protector,
                List.of(provider),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void returnsDisabledWithoutCallingProviderWhenDisabled() {
        BeachWeatherResponse response = service.getBeachWeather(BEACH_ID);
        assertThat(response.enabled()).isFalse();
        assertThat(response.available()).isFalse();
        assertThat(provider.calls.get()).isZero();
    }

    @Test
    void rejectsEnablingWithoutApiKey() {
        assertThatThrownBy(() -> service.updateAdminConfig(
                new AdminWeatherConfigRequest(true, WeatherProviderType.OPENWEATHER, "", 60, 900),
                UUID.randomUUID()))
                .isInstanceOf(WeatherConfigInvalidException.class);
    }

    @Test
    void cachesResultAndRespectsDailyQuotaWithStaleFallback() {
        service.updateAdminConfig(
                new AdminWeatherConfigRequest(true, WeatherProviderType.OPENWEATHER, "secret-token-1234", 60, 1),
                UUID.randomUUID());

        var adminView = service.getAdminConfig();
        assertThat(adminView.enabled()).isTrue();
        assertThat(adminView.hasApiKey()).isTrue();
        assertThat(adminView.maskedApiKey()).endsWith("1234");
        assertThat(adminView.maskedApiKey()).doesNotContain("secret-token");

        // 1a chamada: busca no provider e popula cache (consome 1/1 cota)
        BeachWeatherResponse first = service.getBeachWeather(BEACH_ID);
        assertThat(first.enabled()).isTrue();
        assertThat(first.available()).isTrue();
        assertThat(first.stale()).isFalse();
        assertThat(first.recommendations()).anyMatch(r -> r.contains("Vento forte"));
        assertThat(provider.calls.get()).isEqualTo(1);

        // 2a chamada dentro do TTL: usa cache e não chama provider
        BeachWeatherResponse second = service.getBeachWeather(BEACH_ID);
        assertThat(second.stale()).isFalse();
        assertThat(provider.calls.get()).isEqualTo(1);

        // Expira o cache manualmente e testa fallback stale quando cota diária (1) esgotou
        repo.expireCache(BEACH_ID, NOW.minusSeconds(10));
        BeachWeatherResponse third = service.getBeachWeather(BEACH_ID);
        assertThat(third.available()).isTrue();
        assertThat(third.stale()).isTrue();
        assertThat(provider.calls.get()).isEqualTo(1);
    }

    @Test
    void returnsStaleCacheWhenProviderFails() {
        service.updateAdminConfig(
                new AdminWeatherConfigRequest(true, WeatherProviderType.OPENWEATHER, "secret-token-1234", 60, 900),
                UUID.randomUUID());
        service.getBeachWeather(BEACH_ID);

        repo.expireCache(BEACH_ID, NOW.minusSeconds(10));
        provider.fail = true;
        BeachWeatherResponse fallback = service.getBeachWeather(BEACH_ID);
        assertThat(fallback.available()).isTrue();
        assertThat(fallback.stale()).isTrue();
    }

    private static final class StubProvider implements WeatherProviderPort {
        final AtomicInteger calls = new AtomicInteger();
        boolean fail;

        @Override
        public WeatherProviderType providerType() {
            return WeatherProviderType.OPENWEATHER;
        }

        @Override
        public WeatherSnapshot fetch(double latitude, double longitude, String apiKey) {
            calls.incrementAndGet();
            if (fail) {
                throw new IllegalStateException("timeout simulado");
            }
            return new WeatherSnapshot(
                    new CurrentWeather(29.5, 31.0, 74, 38.0, 48.0, 120, 7.0, "Clouds", "Nublado"),
                    List.of());
        }
    }

    private static final class InMemoryWeatherRepo implements WeatherRepositoryPort {
        private StoredConfig config = new StoredConfig(
                false, WeatherProviderType.OPENWEATHER, null, 60, 900, 0, LocalDate.of(2026, 12, 12), NOW);
        private final Map<UUID, CachedWeather> cache = new HashMap<>();

        @Override
        public StoredConfig loadConfig() {
            return config;
        }

        @Override
        public StoredConfig saveConfig(
                boolean enabled,
                WeatherProviderType provider,
                String encryptedApiKey,
                int cacheTtlMinutes,
                int dailyLimit,
                UUID updatedBy) {
            config = new StoredConfig(
                    enabled,
                    provider,
                    encryptedApiKey,
                    cacheTtlMinutes,
                    dailyLimit,
                    config.dailyCallsCount(),
                    config.quotaDate(),
                    NOW);
            return config;
        }

        @Override
        public Optional<BeachPoint> findBeachPoint(UUID beachId) {
            return beachId.equals(BEACH_ID) ? Optional.of(new BeachPoint(-10.98, -37.04)) : Optional.empty();
        }

        @Override
        public Optional<CachedWeather> findCached(UUID beachId) {
            return Optional.ofNullable(cache.get(beachId));
        }

        @Override
        public void saveCached(
                UUID beachId,
                WeatherProviderType provider,
                BeachWeatherResponse response,
                Instant fetchedAt,
                Instant expiresAt) {
            cache.put(beachId, new CachedWeather(beachId, provider, response, fetchedAt, expiresAt));
        }

        void expireCache(UUID beachId, Instant expiredAt) {
            CachedWeather existing = cache.get(beachId);
            if (existing != null) {
                cache.put(beachId, new CachedWeather(
                        existing.beachId(),
                        existing.provider(),
                        existing.payload(),
                        existing.fetchedAt().minus(Duration.ofHours(2)),
                        expiredAt));
            }
        }

        @Override
        public boolean tryConsumeDailyQuota(LocalDate today, int dailyLimit) {
            int current = today.equals(config.quotaDate()) ? config.dailyCallsCount() : 0;
            if (current >= dailyLimit) {
                return false;
            }
            config = new StoredConfig(
                    config.enabled(),
                    config.provider(),
                    config.encryptedApiKey(),
                    config.cacheTtlMinutes(),
                    config.dailyLimit(),
                    current + 1,
                    today,
                    config.updatedAt());
            return true;
        }
    }
}
