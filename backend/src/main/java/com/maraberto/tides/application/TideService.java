package com.maraberto.tides.application;

import com.maraberto.beaches.api.BeachLocationLookup;
import com.maraberto.tides.api.BeachTideResponse;
import com.maraberto.tides.application.TideProviderPort.TideSnapshot;
import com.maraberto.tides.application.TideRepositoryPort.CachedTide;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Orquestra a consulta de tábua de marés com cache de 12h por praia e coalescência por lock.
 */
@Service
public class TideService {

    private static final Logger log = LoggerFactory.getLogger(TideService.class);
    private static final Duration CACHE_TTL = Duration.ofHours(12);
    private static final ZoneId BRAZIL_ZONE = ZoneId.of("America/Sao_Paulo");
    private static final Set<String> COASTAL_STATES = Set.of(
            "al", "ap", "ba", "ce", "es", "ma", "pa", "pb",
            "pe", "pi", "pr", "rj", "rn", "rs", "sc", "se", "sp");

    private final BeachLocationLookup beachLookup;
    private final TideRepositoryPort repository;
    private final TideProviderPort provider;
    private final Clock clock;
    private final ConcurrentHashMap<UUID, ReentrantLock> beachLocks = new ConcurrentHashMap<>();

    @Autowired
    public TideService(
            BeachLocationLookup beachLookup,
            TideRepositoryPort repository,
            TideProviderPort provider) {
        this(beachLookup, repository, provider, Clock.systemUTC());
    }

    TideService(
            BeachLocationLookup beachLookup,
            TideRepositoryPort repository,
            TideProviderPort provider,
            Clock clock) {
        this.beachLookup = beachLookup;
        this.repository = repository;
        this.provider = provider;
        this.clock = clock;
    }

    public BeachTideResponse getBeachTides(UUID beachId) {
        var geoOpt = beachLookup.findGeoInfo(beachId);
        if (geoOpt.isEmpty()) {
            return BeachTideResponse.unavailable();
        }
        var geo = geoOpt.get();
        String stateLower = geo.stateCode() == null ? "" : geo.stateCode().trim().toLowerCase(Locale.ROOT);
        if (!COASTAL_STATES.contains(stateLower)) {
            return BeachTideResponse.unavailable();
        }

        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, BRAZIL_ZONE);
        Optional<CachedTide> existing = repository.findCached(beachId);
        if (existing.isPresent() && isFreshForToday(existing.get(), now, today)) {
            return withStale(existing.get().payload(), false);
        }

        ReentrantLock lock = beachLocks.computeIfAbsent(beachId, ignored -> new ReentrantLock());
        lock.lock();
        try {
            Optional<CachedTide> rechecked = repository.findCached(beachId);
            if (rechecked.isPresent() && isFreshForToday(rechecked.get(), now, today)) {
                return withStale(rechecked.get().payload(), false);
            }

            try {
                TideSnapshot snapshot = provider.fetch(geo.latitude(), geo.longitude(), stateLower, today);
                if (snapshot.events() == null || snapshot.events().isEmpty()) {
                    return fallbackOrUnavailable(rechecked);
                }
                Instant expiresAt = now.plus(CACHE_TTL);
                BeachTideResponse fresh = new BeachTideResponse(
                        true,
                        false,
                        snapshot.harborName(),
                        snapshot.state(),
                        snapshot.institution(),
                        snapshot.meanLevelMeters(),
                        now,
                        snapshot.events());
                repository.saveCached(beachId, fresh, now, expiresAt);
                return fresh;
            } catch (RuntimeException ex) {
                log.warn("Falha ao consultar Tábua de Maré API: {}", ex.getMessage());
                return fallbackOrUnavailable(rechecked);
            }
        } finally {
            lock.unlock();
        }
    }

    private static boolean isFreshForToday(CachedTide cached, Instant now, LocalDate today) {
        if (!cached.expiresAt().isAfter(now)) {
            return false;
        }
        LocalDate fetchedDate = LocalDate.ofInstant(cached.fetchedAt(), BRAZIL_ZONE);
        return fetchedDate.equals(today);
    }

    private static BeachTideResponse fallbackOrUnavailable(Optional<CachedTide> cached) {
        return cached
                .map(value -> withStale(value.payload(), true))
                .orElseGet(BeachTideResponse::unavailable);
    }

    private static BeachTideResponse withStale(BeachTideResponse payload, boolean stale) {
        if (payload.stale() == stale) {
            return payload;
        }
        return new BeachTideResponse(
                payload.available(),
                stale,
                payload.harborName(),
                payload.state(),
                payload.institution(),
                payload.meanLevelMeters(),
                payload.fetchedAt(),
                payload.events());
    }
}
