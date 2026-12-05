package com.maraberto.occupancy.application;

import com.maraberto.occupancy.domain.OccupancyRateLimitedException;
import com.maraberto.shared.ratelimit.LocalTokenBucketRateLimiter;
import com.maraberto.shared.ratelimit.RateLimitResult;
import com.maraberto.shared.ratelimit.TokenBucketRateLimiter;
import com.maraberto.shared.security.crypto.BlindIndexer;
import org.springframework.stereotype.Component;

/**
 * Rate limit por origem (HMAC do IP) para {@code POST /api/v1/occupancy/samples} (A-02).
 *
 * <p>Combina balde local + Redis em defesa em profundidade, nunca gravando IP em claro.
 */
@Component
public class OccupancyRateLimiter {

    private static final String KEY_PREFIX = "occupancy:rate:";

    private final TokenBucketRateLimiter redisLimiter;
    private final LocalTokenBucketRateLimiter localLimiter = new LocalTokenBucketRateLimiter();
    private final BlindIndexer blindIndexer;
    private final OccupancyRateLimitProperties properties;

    public OccupancyRateLimiter(
            TokenBucketRateLimiter redisLimiter,
            BlindIndexer blindIndexer,
            OccupancyRateLimitProperties properties) {
        this.redisLimiter = redisLimiter;
        this.blindIndexer = blindIndexer;
        this.properties = properties;
    }

    public void check(String clientAddress) {
        if (!properties.isEnabled() || clientAddress == null || clientAddress.isBlank()) {
            return;
        }
        String key = KEY_PREFIX + blindIndexer.index(clientAddress);
        RateLimitResult local = localLimiter.tryConsume(
                key, properties.getCapacity(), properties.getWindow());
        if (!local.allowed()) {
            throw new OccupancyRateLimitedException(local.retryAfterSeconds());
        }
        RateLimitResult shared = redisLimiter.tryConsume(
                key, properties.getCapacity(), properties.getWindow());
        if (!shared.allowed()) {
            throw new OccupancyRateLimitedException(shared.retryAfterSeconds());
        }
    }
}
