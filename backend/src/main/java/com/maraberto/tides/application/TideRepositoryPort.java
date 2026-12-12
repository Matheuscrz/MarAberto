package com.maraberto.tides.application;

import com.maraberto.tides.api.BeachTideResponse;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Cache persistente de tábua de marés por área de banho. */
public interface TideRepositoryPort {

    record CachedTide(
            UUID beachId,
            BeachTideResponse payload,
            Instant fetchedAt,
            Instant expiresAt) {}

    Optional<CachedTide> findCached(UUID beachId);

    void saveCached(UUID beachId, BeachTideResponse response, Instant fetchedAt, Instant expiresAt);
}
