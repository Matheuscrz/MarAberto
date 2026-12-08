package com.maraberto.shared.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.maraberto.emergency.application.EmergencyMetrics;
import com.maraberto.emergency.application.SosMetrics;
import com.maraberto.identity.application.IdentityOutboxMetrics;
import com.maraberto.realtime.infra.RealtimeMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;

class ObservabilityMetricsTests {

    @Test
    void exposesSosBusinessMetricsWithPrometheusNames() {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        SosMetrics metrics = new SosMetrics(registry);

        metrics.callCreated();
        metrics.dispatchWithoutRecipient();
        metrics.dispatchesNotified(2, 3);
        metrics.escalationOpened(2);
        metrics.escalationFailure("no_coordinator");
        metrics.timeToNotify(Duration.ofMillis(250));
        metrics.timeToAck(Duration.ofSeconds(5));

        String scrape = registry.scrape();
        assertThat(scrape).contains("sos_opened_total 1.0");
        assertThat(scrape).contains("sos_dispatch_without_recipient_total 1.0");
        assertThat(scrape).contains("sos_dispatches_by_round_total{round=\"2\"} 3.0");
        assertThat(scrape).contains("sos_escalation_opened_total{round=\"2\"} 1.0");
        assertThat(scrape).contains("sos_escalation_failures_total{reason=\"no_coordinator\"} 1.0");
        assertThat(scrape).contains("sos_time_to_notify_seconds_count 1\n");
        assertThat(scrape).contains("sos_time_to_ack_seconds_count 1\n");
    }

    @Test
    void exposesEmergencyGaugesFromDatabaseCounts() {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM emergency_calls"), eq(Long.class)))
                .thenReturn(2L);
        when(jdbc.queryForObject(
                startsWith("SELECT COUNT(*) FROM emergency_outbox_events WHERE status = 'PENDING'"),
                eq(Long.class)))
                .thenReturn(4L);
        when(jdbc.queryForObject(
                startsWith("SELECT COUNT(*) FROM emergency_outbox_events WHERE status = 'FAILED'"),
                eq(Long.class)))
                .thenReturn(1L);
        when(jdbc.queryForObject(startsWith("SELECT COALESCE"), eq(Number.class)))
                .thenReturn(42.0);

        new EmergencyMetrics(registry, jdbc).refresh();

        String scrape = registry.scrape();
        assertThat(scrape).contains("sos_unacked_current 2.0");
        assertThat(scrape).contains(
                "outbox_incomplete_events{outbox=\"emergency\",status=\"pending\"} 4.0");
        assertThat(scrape).contains(
                "outbox_incomplete_events{outbox=\"emergency\",status=\"failed\"} 1.0");
        assertThat(scrape).contains(
                "outbox_oldest_pending_age_seconds{outbox=\"emergency\"} 42.0");
    }

    @Test
    void exposesIdentityOutboxGauges() {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(
                startsWith("SELECT COUNT(*) FROM identity_outbox_events WHERE status = 'PENDING'"),
                eq(Long.class)))
                .thenReturn(7L);
        when(jdbc.queryForObject(
                startsWith("SELECT COUNT(*) FROM identity_outbox_events WHERE status = 'FAILED'"),
                eq(Long.class)))
                .thenReturn(0L);
        when(jdbc.queryForObject(startsWith("SELECT COALESCE"), eq(Number.class)))
                .thenReturn(5.0);

        new IdentityOutboxMetrics(registry, jdbc).refresh();

        String scrape = registry.scrape();
        assertThat(scrape).contains(
                "outbox_incomplete_events{outbox=\"identity\",status=\"pending\"} 7.0");
        assertThat(scrape).contains(
                "outbox_incomplete_events{outbox=\"identity\",status=\"failed\"} 0.0");
        assertThat(scrape).contains(
                "outbox_oldest_pending_age_seconds{outbox=\"identity\"} 5.0");
    }

    @Test
    @SuppressWarnings("unchecked")
    void exposesRealtimeFailureCounters() {
        PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        ObjectProvider<AmqpAdmin> adminProvider = mock(ObjectProvider.class);
        when(adminProvider.getIfAvailable()).thenReturn(null);
        RealtimeMetrics metrics = new RealtimeMetrics(registry, adminProvider, false);

        metrics.pushFailure("FCM");
        metrics.retry("q.sos.realtime");
        metrics.dlq("q.sos.push");

        String scrape = registry.scrape();
        assertThat(scrape).contains("push_delivery_failures_total{channel=\"FCM\"} 1.0");
        assertThat(scrape).contains("sos_amqp_retry_total{queue=\"q.sos.realtime\"} 1.0");
        assertThat(scrape).contains("sos_amqp_dlq_total{queue=\"q.sos.push\"} 1.0");
    }

    @Test
    void keepsZeroValuesWhenDatabaseRefreshFails() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(startsWith("SELECT"), eq(Long.class)))
                .thenThrow(new IllegalStateException("db down"));
        when(jdbc.queryForObject(startsWith("SELECT COALESCE"), eq(Number.class)))
                .thenThrow(new IllegalStateException("db down"));

        new EmergencyMetrics(registry, jdbc).refresh();

        assertThat(registry.get("sos.unacked.current").gauge().value()).isZero();
        assertThat(registry.find("outbox.incomplete.events")
                .tags("outbox", "emergency", "status", "pending")
                .gauge()
                .value()).isZero();
    }
}
