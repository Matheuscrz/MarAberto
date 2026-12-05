package com.maraberto.occupancy;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.maraberto.occupancy.application.OccupancyRateLimitProperties;
import com.maraberto.occupancy.application.OccupancyRateLimiter;
import com.maraberto.occupancy.domain.OccupancyRateLimitedException;
import com.maraberto.shared.ratelimit.RateLimitResult;
import com.maraberto.shared.ratelimit.TokenBucketRateLimiter;
import com.maraberto.shared.security.crypto.BlindIndexer;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class OccupancyRateLimiterTests {

    @Test
    void blocksSingleIpBeforeReachingQuorumOfFiveDistinctTokens() {
        TokenBucketRateLimiter redisLimiter = mock(TokenBucketRateLimiter.class);
        when(redisLimiter.tryConsume(anyString(), anyInt(), any(Duration.class)))
                .thenReturn(RateLimitResult.permit());
        BlindIndexer blindIndexer = mock(BlindIndexer.class);
        when(blindIndexer.index("203.0.113.10")).thenReturn("hmac-ip-1");

        OccupancyRateLimitProperties props = new OccupancyRateLimitProperties();
        props.setEnabled(true);
        props.setCapacity(3);
        props.setWindow(Duration.ofMinutes(15));

        OccupancyRateLimiter limiter = new OccupancyRateLimiter(redisLimiter, blindIndexer, props);

        limiter.check("203.0.113.10");
        limiter.check("203.0.113.10");
        limiter.check("203.0.113.10");

        assertThatThrownBy(() -> limiter.check("203.0.113.10"))
                .isInstanceOf(OccupancyRateLimitedException.class);
    }
}
