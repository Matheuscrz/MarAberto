package com.maraberto.analytics.application;

import com.maraberto.analytics.infra.OccupancyRollupRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Job agendado que consolida periodicamente o histórico horário anônimo de
 * ocupação antes do expurgo de 24 h das amostras brutas.
 */
@Component
@ConditionalOnProperty(
        prefix = "maraberto.analytics",
        name = "occupancy-rollup-enabled",
        havingValue = "true",
        matchIfMissing = true)
public class OccupancyRollupJob {

    private static final Logger log = LoggerFactory.getLogger(OccupancyRollupJob.class);

    private final OccupancyRollupRepository repository;
    private final AnalyticsProperties properties;

    public OccupancyRollupJob(OccupancyRollupRepository repository, AnalyticsProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    @Scheduled(
            fixedDelayString = "${maraberto.analytics.occupancy-rollup-delay:PT15M}",
            initialDelayString = "${maraberto.analytics.occupancy-rollup-initial-delay:PT2M}")
    public void run() {
        Instant now = Instant.now();
        int lookback = Math.max(1, properties.getOccupancyRollupLookbackHours());
        Instant start = now.minus(lookback, ChronoUnit.HOURS);
        int updated = repository.rollupWindow(start, now);
        if (updated > 0) {
            log.debug("Occupancy hourly rollup consolidated {} rows", updated);
        }
    }
}
