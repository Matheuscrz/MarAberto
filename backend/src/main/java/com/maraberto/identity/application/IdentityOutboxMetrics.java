package com.maraberto.identity.application;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Gauges da outbox de e-mails do módulo {@code identity}.
 *
 * <p>Mesmo contrato da outbox do SOS: contagem no banco atualizada por job e
 * agregada com {@code max()} no PromQL quando houver mais de uma instância.
 */
@Component
public class IdentityOutboxMetrics {

    private static final Logger log = LoggerFactory.getLogger(IdentityOutboxMetrics.class);

    private static final String PENDING_SQL = """
            SELECT COUNT(*) FROM identity_outbox_events WHERE status = 'PENDING'
            """;

    private static final String FAILED_SQL = """
            SELECT COUNT(*) FROM identity_outbox_events WHERE status = 'FAILED'
            """;

    private static final String OLDEST_PENDING_SQL = """
            SELECT COALESCE(EXTRACT(EPOCH FROM (NOW() - MIN(occurred_at))), 0)
            FROM identity_outbox_events
            WHERE status = 'PENDING'
            """;

    private final JdbcTemplate jdbc;
    private final AtomicLong pending = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private final AtomicLong oldestPendingAge = new AtomicLong();

    public IdentityOutboxMetrics(MeterRegistry registry, JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        Gauge.builder("outbox.incomplete.events", pending, AtomicLong::get)
                .description("Eventos ainda não publicados na outbox")
                .tag("outbox", "identity")
                .tag("status", "pending")
                .register(registry);
        Gauge.builder("outbox.incomplete.events", failed, AtomicLong::get)
                .description("Eventos que esgotaram as tentativas na outbox")
                .tag("outbox", "identity")
                .tag("status", "failed")
                .register(registry);
        Gauge.builder("outbox.oldest.pending.age.seconds", oldestPendingAge, AtomicLong::get)
                .description("Idade do evento pendente mais antigo da outbox")
                .tag("outbox", "identity")
                .register(registry);
    }

    @Scheduled(fixedDelayString = "${maraberto.observability.metrics.refresh-interval-ms:10000}")
    public void refresh() {
        try {
            pending.set(count(PENDING_SQL));
            failed.set(count(FAILED_SQL));
            oldestPendingAge.set(seconds(OLDEST_PENDING_SQL));
        } catch (RuntimeException exception) {
            log.debug("Falha ao atualizar as métricas da outbox de identidade: {}",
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
