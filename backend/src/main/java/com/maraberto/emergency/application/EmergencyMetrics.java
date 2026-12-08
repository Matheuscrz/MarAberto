package com.maraberto.emergency.application;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Gauges do SOS e da outbox de emergência.
 *
 * <p>Os valores vêm de contagens no banco, atualizadas por job: o scrape do
 * Prometheus nunca dispara consulta SQL. Em múltiplas instâncias o PromQL deve
 * agregar com {@code max()}, porque o retrato do banco é o mesmo em todas.
 */
@Component
public class EmergencyMetrics {

    private static final Logger log = LoggerFactory.getLogger(EmergencyMetrics.class);

    private static final String UNACKED_SQL = """
            SELECT COUNT(*) FROM emergency_calls
            WHERE status = 'DISPATCHED' AND synthetic = FALSE
            """;

    private static final String OUTBOX_PENDING_SQL = """
            SELECT COUNT(*) FROM emergency_outbox_events WHERE status = 'PENDING'
            """;

    private static final String OUTBOX_FAILED_SQL = """
            SELECT COUNT(*) FROM emergency_outbox_events WHERE status = 'FAILED'
            """;

    private static final String OUTBOX_OLDEST_PENDING_SQL = """
            SELECT COALESCE(EXTRACT(EPOCH FROM (NOW() - MIN(occurred_at))), 0)
            FROM emergency_outbox_events
            WHERE status = 'PENDING'
            """;

    private final JdbcTemplate jdbc;
    private final AtomicLong unacked = new AtomicLong();
    private final AtomicLong outboxPending = new AtomicLong();
    private final AtomicLong outboxFailed = new AtomicLong();
    private final AtomicLong outboxOldestPendingAge = new AtomicLong();

    public EmergencyMetrics(MeterRegistry registry, JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        Gauge.builder("sos.unacked.current", unacked, AtomicLong::get)
                .description("Chamados SOS reais aguardando ACK")
                .register(registry);
        Gauge.builder("outbox.incomplete.events", outboxPending, AtomicLong::get)
                .description("Eventos ainda não publicados na outbox")
                .tag("outbox", "emergency")
                .tag("status", "pending")
                .register(registry);
        Gauge.builder("outbox.incomplete.events", outboxFailed, AtomicLong::get)
                .description("Eventos que esgotaram as tentativas na outbox")
                .tag("outbox", "emergency")
                .tag("status", "failed")
                .register(registry);
        Gauge.builder("outbox.oldest.pending.age.seconds", outboxOldestPendingAge, AtomicLong::get)
                .description("Idade do evento pendente mais antigo da outbox")
                .tag("outbox", "emergency")
                .register(registry);
    }

    @Scheduled(fixedDelayString = "${maraberto.observability.metrics.refresh-interval-ms:10000}")
    public void refresh() {
        try {
            unacked.set(count(UNACKED_SQL));
            outboxPending.set(count(OUTBOX_PENDING_SQL));
            outboxFailed.set(count(OUTBOX_FAILED_SQL));
            outboxOldestPendingAge.set(seconds(OUTBOX_OLDEST_PENDING_SQL));
        } catch (RuntimeException exception) {
            // Métrica não pode derrubar o job nem poluir o log a cada ciclo.
            log.debug("Falha ao atualizar as métricas do SOS: {}",
                    exception.getClass().getSimpleName());
        }
    }

    private long count(String sql) {
        Long value = jdbc.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private long seconds(String sql) {
        Number value = jdbc.queryForObject(sql, Number.class);
        return value == null ? 0 : Math.max(0, value.longValue());
    }
}
