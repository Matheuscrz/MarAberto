package com.maraberto.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.maraberto.analytics.application.AnalyticsProperties;
import com.maraberto.analytics.application.AnalyticsService;
import com.maraberto.analytics.domain.AnalyticsFilter;
import com.maraberto.analytics.domain.HeatmapLayer;
import com.maraberto.analytics.domain.InvalidAnalyticsQueryException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AnalyticsServiceTests {

    private AnalyticsProperties properties;
    private AnalyticsService service;

    @BeforeEach
    void setUp() {
        properties = new AnalyticsProperties();
        service = new AnalyticsService(null, properties, Duration.ofMinutes(15));
    }

    @Test
    void resolvesDefaultRangeAndTimezoneWhenOmitted() {
        UUID userId = UUID.randomUUID();
        AnalyticsFilter filter = service.resolveFilter(null, null, null, null, null, userId, true);

        assertThat(filter.timezoneId()).isEqualTo("America/Sao_Paulo");
        assertThat(Duration.between(filter.from(), filter.to()).toDays())
                .isEqualTo(properties.getDefaultRangeDays());
    }

    @Test
    void rejectsInvertedOrOversizedRange() {
        Instant now = Instant.now();
        UUID userId = UUID.randomUUID();

        assertThatThrownBy(() -> service.resolveFilter(now, now, null, null, null, userId, true))
                .isInstanceOf(InvalidAnalyticsQueryException.class)
                .hasMessageContaining("anterior");

        Instant tooOld = now.minus(400, ChronoUnit.DAYS);
        assertThatThrownBy(() -> service.resolveFilter(tooOld, now, null, null, null, userId, true))
                .isInstanceOf(InvalidAnalyticsQueryException.class)
                .hasMessageContaining("máximo");
    }

    @Test
    void rejectsInvalidTimezoneAndHeatmapParameters() {
        Instant to = Instant.now();
        Instant from = to.minus(7, ChronoUnit.DAYS);
        UUID userId = UUID.randomUUID();

        assertThatThrownBy(() -> service.resolveFilter(from, to, null, null, "Mars/Phobos", userId, true))
                .isInstanceOf(InvalidAnalyticsQueryException.class)
                .hasMessageContaining("Fuso horário");

        AnalyticsFilter valid = service.resolveFilter(from, to, null, null, "America/Sao_Paulo", userId, true);
        assertThatThrownBy(() -> service.heatmap(valid, HeatmapLayer.OCCURRENCES, "INVALID", 150))
                .isInstanceOf(InvalidAnalyticsQueryException.class)
                .hasMessageContaining("Natureza");

        assertThatThrownBy(() -> service.heatmap(valid, HeatmapLayer.OCCURRENCES, null, 20))
                .isInstanceOf(InvalidAnalyticsQueryException.class)
                .hasMessageContaining("cellMeters");
    }
}
