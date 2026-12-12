package com.maraberto.beaches.application;

import com.maraberto.beaches.api.AdminWeatherConfigRequest;
import com.maraberto.beaches.api.AdminWeatherConfigResponse;
import com.maraberto.beaches.api.BeachWeatherResponse;
import com.maraberto.beaches.api.WeatherProviderType;
import com.maraberto.beaches.application.WeatherRepositoryPort.CachedWeather;
import com.maraberto.beaches.application.WeatherRepositoryPort.StoredConfig;
import com.maraberto.shared.security.crypto.SensitiveDataProtector;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Orquestra o acesso controlado às APIs externas de clima (RF30 / ADR-004).
 *
 * <p>Garante cache compartilhado no banco, coalescência por praia via {@link ReentrantLock}
 * e teto diário atômico para nunca ultrapassar a cota gratuita do provedor.
 */
@Service
public class WeatherService {

    private static final Logger log = LoggerFactory.getLogger(WeatherService.class);

    private final WeatherRepositoryPort repository;
    private final SensitiveDataProtector protector;
    private final Map<WeatherProviderType, WeatherProviderPort> providers;
    private final Clock clock;
    private final ConcurrentHashMap<UUID, ReentrantLock> beachLocks = new ConcurrentHashMap<>();

    @Autowired
    public WeatherService(
            WeatherRepositoryPort repository,
            SensitiveDataProtector protector,
            List<WeatherProviderPort> providerList) {
        this(repository, protector, providerList, Clock.systemUTC());
    }

    WeatherService(
            WeatherRepositoryPort repository,
            SensitiveDataProtector protector,
            List<WeatherProviderPort> providerList,
            Clock clock) {
        this.repository = repository;
        this.protector = protector;
        this.clock = clock;
        EnumMap<WeatherProviderType, WeatherProviderPort> map = new EnumMap<>(WeatherProviderType.class);
        for (WeatherProviderPort port : providerList) {
            map.put(port.providerType(), port);
        }
        this.providers = Map.copyOf(map);
    }

    public AdminWeatherConfigResponse getAdminConfig() {
        return toAdminResponse(repository.loadConfig());
    }

    public AdminWeatherConfigResponse updateAdminConfig(AdminWeatherConfigRequest request, UUID actorId) {
        StoredConfig current = repository.loadConfig();
        String incomingKey = request.apiKey() == null ? "" : request.apiKey().trim();

        String encryptedKey;
        if (!incomingKey.isEmpty()) {
            encryptedKey = protector.encrypt(incomingKey, SensitiveDataProtector.AAD_WEATHER_API_KEY);
        } else {
            encryptedKey = current.encryptedApiKey();
        }

        if (request.enabled() && (encryptedKey == null || encryptedKey.isBlank())) {
            throw new WeatherConfigInvalidException(
                    "Informe o token da API meteorológica para habilitar o recurso.");
        }

        StoredConfig saved = repository.saveConfig(
                request.enabled(),
                request.provider(),
                encryptedKey,
                request.cacheTtlMinutes(),
                request.dailyLimit(),
                actorId);
        return toAdminResponse(saved);
    }

    public BeachWeatherResponse getBeachWeather(UUID beachId) {
        StoredConfig config = repository.loadConfig();
        if (!config.enabled() || config.encryptedApiKey() == null || config.encryptedApiKey().isBlank()) {
            return BeachWeatherResponse.disabled();
        }

        var point = repository.findBeachPoint(beachId)
                .orElseThrow(() -> new BeachNotFoundException(beachId));

        Instant now = clock.instant();
        Optional<CachedWeather> existing = repository.findCached(beachId);
        if (existing.isPresent() && existing.get().expiresAt().isAfter(now)) {
            return withStale(existing.get().payload(), false);
        }

        ReentrantLock lock = beachLocks.computeIfAbsent(beachId, ignored -> new ReentrantLock());
        lock.lock();
        try {
            Optional<CachedWeather> rechecked = repository.findCached(beachId);
            if (rechecked.isPresent() && rechecked.get().expiresAt().isAfter(now)) {
                return withStale(rechecked.get().payload(), false);
            }

            WeatherProviderPort provider = providers.get(config.provider());
            if (provider == null) {
                return fallbackOrUnavailable(rechecked, config.provider());
            }

            LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
            if (!repository.tryConsumeDailyQuota(today, config.dailyLimit())) {
                log.warn("Cota diária de clima atingida ({} consultas). Servindo cache em modo stale.",
                        config.dailyLimit());
                return fallbackOrUnavailable(rechecked, config.provider());
            }

            try {
                String apiKey = protector.decrypt(
                        config.encryptedApiKey(), SensitiveDataProtector.AAD_WEATHER_API_KEY);
                WeatherSnapshot snapshot = provider.fetch(point.latitude(), point.longitude(), apiKey);
                List<String> recommendations = WeatherRecommendationEngine.recommend(
                        snapshot.current(), snapshot.forecast());
                Instant expiresAt = now.plus(Duration.ofMinutes(config.cacheTtlMinutes()));
                BeachWeatherResponse fresh = new BeachWeatherResponse(
                        true,
                        true,
                        false,
                        config.provider(),
                        now,
                        expiresAt,
                        snapshot.current(),
                        snapshot.forecast(),
                        recommendations);
                repository.saveCached(beachId, config.provider(), fresh, now, expiresAt);
                return fresh;
            } catch (RuntimeException ex) {
                log.warn("Falha ao consultar provedor climático {}: {}",
                        config.provider(), ex.getMessage());
                return fallbackOrUnavailable(rechecked, config.provider());
            }
        } finally {
            lock.unlock();
        }
    }

    private static BeachWeatherResponse fallbackOrUnavailable(
            Optional<CachedWeather> cached, WeatherProviderType provider) {
        return cached
                .map(value -> withStale(value.payload(), true))
                .orElseGet(() -> BeachWeatherResponse.unavailable(provider));
    }

    private static BeachWeatherResponse withStale(BeachWeatherResponse payload, boolean stale) {
        if (payload.stale() == stale) {
            return payload;
        }
        return new BeachWeatherResponse(
                payload.enabled(),
                payload.available(),
                stale,
                payload.provider(),
                payload.fetchedAt(),
                payload.expiresAt(),
                payload.current(),
                payload.forecast(),
                payload.recommendations());
    }

    private AdminWeatherConfigResponse toAdminResponse(StoredConfig config) {
        boolean hasKey = config.encryptedApiKey() != null && !config.encryptedApiKey().isBlank();
        String masked = null;
        if (hasKey) {
            try {
                String plain = protector.decrypt(
                        config.encryptedApiKey(), SensitiveDataProtector.AAD_WEATHER_API_KEY);
                masked = maskToken(plain);
            } catch (RuntimeException ignored) {
                masked = "••••••••";
            }
        }
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        int effectiveCount = today.equals(config.quotaDate()) ? config.dailyCallsCount() : 0;
        return new AdminWeatherConfigResponse(
                config.enabled(),
                config.provider(),
                hasKey,
                masked,
                config.cacheTtlMinutes(),
                config.dailyLimit(),
                effectiveCount,
                today,
                config.updatedAt());
    }

    private static String maskToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String trimmed = token.trim();
        if (trimmed.length() <= 4) {
            return "••••";
        }
        return "••••••••" + trimmed.substring(trimmed.length() - 4);
    }
}
