package com.maraberto.analytics.application;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Expira PDFs vencidos (removendo o objeto do storage) e expurga o histórico
 * terminal antigo. Separado do worker de geração para não disputar o lock de
 * geração nem rodar a cada varredura da fila.
 */
@Component
@ConditionalOnProperty(
        prefix = "maraberto.analytics",
        name = "report-worker-enabled",
        havingValue = "true",
        matchIfMissing = true)
public class AnalyticsReportCleanupJob {

    private static final long CLEANUP_LOCK_KEY = 730104L;

    private final AnalyticsReportService reportService;
    private final JdbcTemplate jdbc;

    public AnalyticsReportCleanupJob(AnalyticsReportService reportService, JdbcTemplate jdbc) {
        this.reportService = reportService;
        this.jdbc = jdbc;
    }

    @Scheduled(
            fixedDelayString = "${maraberto.analytics.report-cleanup-delay:PT10M}",
            initialDelayString = "${maraberto.analytics.report-cleanup-initial-delay:PT3M}")
    public void scheduledCleanup() {
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            boolean acquired = false;
            try (PreparedStatement ps = connection.prepareStatement("SELECT pg_try_advisory_lock(?)")) {
                ps.setLong(1, CLEANUP_LOCK_KEY);
                try (ResultSet rs = ps.executeQuery()) {
                    acquired = rs.next() && rs.getBoolean(1);
                }
            }
            if (!acquired) {
                return null;
            }
            try {
                reportService.cleanupExpired();
            } finally {
                try (PreparedStatement ps = connection.prepareStatement("SELECT pg_advisory_unlock(?)")) {
                    ps.setLong(1, CLEANUP_LOCK_KEY);
                    ps.execute();
                }
            }
            return null;
        });
    }
}
