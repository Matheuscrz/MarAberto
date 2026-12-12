package com.maraberto.tides.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.maraberto.beaches.api.BeachGeoInfo;
import com.maraberto.beaches.api.BeachLocationLookup;
import com.maraberto.tides.api.BeachTideResponse;
import com.maraberto.tides.api.BeachTideResponse.TideEvent;
import com.maraberto.tides.application.TideProviderPort.TideSnapshot;
import com.maraberto.tides.application.TideRepositoryPort.CachedTide;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class TideServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-12T15:00:00Z");
    private static final UUID COASTAL_BEACH = UUID.randomUUID();
    private static final UUID INLAND_BEACH = UUID.randomUUID();

    @Test
    void cachesTidesForCoastalBeachAndFallsBackToStaleOnError() {
        var repo = new InMemoryTideRepo();
        var calls = new AtomicInteger();
        final boolean[] fail = {false};

        TideProviderPort provider = (lat, lon, state, date) -> {
            calls.incrementAndGet();
            if (fail[0]) {
                throw new IllegalStateException("erro simulado");
            }
            return new TideSnapshot(
                    "PORTO DE ARACAJU (SE)",
                    "se",
                    "DHN",
                    1.15,
                    List.of(
                            new TideEvent("06:01", 1.87, "HIGH"),
                            new TideEvent("12:04", 0.35, "LOW")));
        };

        BeachLocationLookup lookup = id -> {
            if (id.equals(COASTAL_BEACH)) {
                return Optional.of(new BeachGeoInfo(id, "SE", -10.98, -37.04));
            }
            if (id.equals(INLAND_BEACH)) {
                return Optional.of(new BeachGeoInfo(id, "MG", -19.9, -43.9));
            }
            return Optional.empty();
        };

        var service = new TideService(lookup, repo, provider, Clock.fixed(NOW, ZoneOffset.UTC));

        // Estado sem litoral não chama API externa
        assertThat(service.getBeachTides(INLAND_BEACH).available()).isFalse();
        assertThat(calls.get()).isZero();

        // 1a consulta costeira popula cache
        BeachTideResponse first = service.getBeachTides(COASTAL_BEACH);
        assertThat(first.available()).isTrue();
        assertThat(first.stale()).isFalse();
        assertThat(first.events()).hasSize(2);
        assertThat(calls.get()).isEqualTo(1);

        // 2a consulta lê do cache
        BeachTideResponse second = service.getBeachTides(COASTAL_BEACH);
        assertThat(second.stale()).isFalse();
        assertThat(calls.get()).isEqualTo(1);

        // Expira cache e simula falha externa -> devolve stale
        repo.expire(COASTAL_BEACH, NOW.minusSeconds(10));
        fail[0] = true;
        BeachTideResponse fallback = service.getBeachTides(COASTAL_BEACH);
        assertThat(fallback.available()).isTrue();
        assertThat(fallback.stale()).isTrue();
    }

    private static final class InMemoryTideRepo implements TideRepositoryPort {
        private final Map<UUID, CachedTide> cache = new HashMap<>();

        @Override
        public Optional<CachedTide> findCached(UUID beachId) {
            return Optional.ofNullable(cache.get(beachId));
        }

        @Override
        public void saveCached(
                UUID beachId,
                BeachTideResponse response,
                Instant fetchedAt,
                Instant expiresAt) {
            cache.put(beachId, new CachedTide(beachId, response, fetchedAt, expiresAt));
        }

        void expire(UUID beachId, Instant expiredAt) {
            var existing = cache.get(beachId);
            if (existing != null) {
                cache.put(beachId, new CachedTide(
                        existing.beachId(), existing.payload(), existing.fetchedAt(), expiredAt));
            }
        }
    }
}
