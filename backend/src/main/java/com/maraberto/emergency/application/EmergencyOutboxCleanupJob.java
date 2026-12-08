package com.maraberto.emergency.application;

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
 * Expurgo periódico de eventos já publicados na outbox de emergência
 * ({@code emergency_outbox_events}), evitando crescimento indefinido da tabela.
 */
@Component
public class EmergencyOutboxCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(EmergencyOutboxCleanupJob.class);

    private final JdbcTemplate jdbc;
    private final Duration retention;

    public EmergencyOutboxCleanupJob(
            JdbcTemplate jdbc,
            @Value("${maraberto.emergency.outbox.published-retention:P7D}") Duration retention) {
        this.jdbc = jdbc;
        this.retention = retention;
    }

    @Scheduled(
            fixedDelayString = "${maraberto.emergency.outbox.cleanup-interval:PT6H}",
            initialDelayString = "${maraberto.emergency.outbox.cleanup-initial-delay:PT20M}")
    @Transactional
    public void purgePublished() {
        Timestamp cutoff = Timestamp.from(Instant.now().minus(retention));
        int deleted = jdbc.update("""
                DELETE FROM emergency_outbox_events
                 WHERE status = 'PUBLISHED'
                   AND published_at IS NOT NULL
                   AND published_at < ?
                """, cutoff);
        if (deleted > 0) {
            log.info("Expurgo da outbox de emergência removeu {} evento(s) publicado(s)", deleted);
        }
    }
}
