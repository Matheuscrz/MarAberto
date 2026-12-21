package com.maraberto.emergency.application;

import com.maraberto.shared.observability.CorrelationContext;
import java.sql.Timestamp;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Expurgo periódico de chamados sintéticos antigos da sonda de observabilidade
 * ({@code synthetic = TRUE}) e seus respectivos eventos na outbox.
 */
@Component
public class SyntheticSosProbeCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(SyntheticSosProbeCleanupJob.class);

    private final JdbcTemplate jdbc;
    private final SyntheticProbeProperties properties;

    public SyntheticSosProbeCleanupJob(JdbcTemplate jdbc, SyntheticProbeProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @Scheduled(
            fixedDelayString = "${maraberto.observability.synthetic-probe.cleanup-interval:PT1H}",
            initialDelayString = "${maraberto.observability.synthetic-probe.cleanup-initial-delay:PT15M}")
    @Transactional
    public void purgeSyntheticCalls() {
        Boolean acquired = jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(730103)", Boolean.class);
        if (!Boolean.TRUE.equals(acquired)) {
            return;
        }
        try (CorrelationContext.Scope scope =
                CorrelationContext.jobScope("synthetic-sos-probe-cleanup")) {
            Timestamp cutoff = Timestamp.from(Instant.now().minus(properties.retention()));
            jdbc.update("""
                    DELETE FROM emergency_outbox_events
                     WHERE aggregate_id IN (
                         SELECT id FROM emergency_calls
                          WHERE synthetic = TRUE
                            AND created_at < ?
                     )
                    """, cutoff);
            int deletedCalls = jdbc.update("""
                    DELETE FROM emergency_calls
                     WHERE synthetic = TRUE
                       AND created_at < ?
                    """, cutoff);
            if (deletedCalls > 0) {
                log.info("Expurgo da sonda sintética removeu {} chamado(s)", deletedCalls);
            }
        }
    }
}
