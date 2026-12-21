package com.maraberto.analytics.application;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Mantém a materialized view {@code analytics_hourly_mv} atualizada com
 * {@code REFRESH MATERIALIZED VIEW CONCURRENTLY}.
 *
 * <p>O {@code CONCURRENTLY} não bloqueia leituras e o
 * {@code pg_try_advisory_lock} adquirido e liberado na mesma conexão evita que
 * duas instâncias disputem o refresh. O lock e o refresh rodam fora de
 * transação explícita, como exige o {@code CONCURRENTLY}.
 */
@Component
@ConditionalOnProperty(
        prefix = "maraberto.analytics",
        name = "mv-refresh-enabled",
        havingValue = "true",
        matchIfMissing = true)
public class AnalyticsMaterializedViewRefreshJob {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsMaterializedViewRefreshJob.class);
    private static final long REFRESH_LOCK = 0x41484D56L; // "AHMV"

    private final DataSource dataSource;

    public AnalyticsMaterializedViewRefreshJob(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Scheduled(
            fixedDelayString = "${maraberto.analytics.mv-refresh-delay:PT5M}",
            initialDelayString = "${maraberto.analytics.mv-refresh-initial-delay:PT1M}")
    public void scheduledRefresh() {
        refreshNow();
    }

    /** Executa o refresh se o lock consultivo estiver livre. */
    public boolean refreshNow() {
        try (Connection connection = dataSource.getConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(true);
            boolean locked = false;
            try {
                if (!tryLock(connection)) {
                    log.debug("Refresh de analytics_hourly_mv já em curso em outra sessão");
                    return false;
                }
                locked = true;
                long start = System.nanoTime();
                try (Statement statement = connection.createStatement()) {
                    statement.execute("REFRESH MATERIALIZED VIEW CONCURRENTLY analytics_hourly_mv");
                }
                long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
                log.debug("analytics_hourly_mv atualizada em {} ms", elapsedMs);
                return true;
            } finally {
                if (locked) {
                    try (PreparedStatement ps = connection.prepareStatement("SELECT pg_advisory_unlock(?)")) {
                        ps.setLong(1, REFRESH_LOCK);
                        try (ResultSet rs = ps.executeQuery()) {
                            rs.next();
                        }
                    }
                }
                connection.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException ex) {
            log.warn("Falha ao atualizar analytics_hourly_mv: {}", ex.getMessage());
            return false;
        }
    }

    private static boolean tryLock(Connection connection) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT pg_try_advisory_lock(?)")) {
            ps.setLong(1, REFRESH_LOCK);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBoolean(1);
            }
        }
    }
}
