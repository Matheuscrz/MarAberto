package com.maraberto.emergency.application;

import com.maraberto.shared.observability.CorrelationContext;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Expurgo periódico de eventos já publicados ou falhos na outbox de emergência
 * ({@code emergency_outbox_events}), evitando crescimento indefinido da tabela.
 */
@Component
public class EmergencyOutboxCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(EmergencyOutboxCleanupJob.class);

    private final JdbcTemplate jdbc;
    private final Duration publishedRetention;
    private final Duration failedRetention;

    public EmergencyOutboxCleanupJob(
            JdbcTemplate jdbc,
            @Value("${maraberto.emergency.outbox.published-retention:P7D}") Duration publishedRetention,
            @Value("${maraberto.emergency.outbox.failed-retention:P30D}") Duration failedRetention) {
        this.jdbc = jdbc;
        this.publishedRetention = publishedRetention;
        this.failedRetention = failedRetention;
    }

    @Scheduled(
            fixedDelayString = "${maraberto.emergency.outbox.cleanup-interval:PT6H}",
            initialDelayString = "${maraberto.emergency.outbox.cleanup-initial-delay:PT20M}")
    @Transactional
    public void purgePublished() {
        Boolean acquired = jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(730102)", Boolean.class);
        if (!Boolean.TRUE.equals(acquired)) {
            return;
        }
        try (CorrelationContext.Scope scope =
                CorrelationContext.jobScope("emergency-outbox-cleanup")) {
            Instant now = Instant.now();
            Timestamp publishedCutoff = Timestamp.from(now.minus(publishedRetention));
            int deletedPublished = jdbc.update("""
                    DELETE FROM emergency_outbox_events
                     WHERE status = 'PUBLISHED'
                       AND published_at IS NOT NULL
                       AND published_at < ?
                    """, publishedCutoff);
            Timestamp failedCutoff = Timestamp.from(now.minus(failedRetention));
            int deletedFailed = jdbc.update("""
                    DELETE FROM emergency_outbox_events
                     WHERE status = 'FAILED'
                       AND occurred_at < ?
                    """, failedCutoff);
            if (deletedPublished > 0 || deletedFailed > 0) {
                log.info("Expurgo da outbox de emergência removeu {} publicado(s) e {} falho(s)",
                        deletedPublished, deletedFailed);
            }
        }
    }
}
