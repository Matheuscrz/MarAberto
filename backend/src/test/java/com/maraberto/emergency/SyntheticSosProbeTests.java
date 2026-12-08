package com.maraberto.emergency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.maraberto.emergency.application.DispatchService;
import com.maraberto.emergency.application.EmergencyOutboxPublisher;
import com.maraberto.emergency.application.SyntheticProbeProperties;
import com.maraberto.emergency.application.SyntheticSosProbe;
import com.maraberto.emergency.application.SyntheticSosProbeCleanupJob;
import com.maraberto.emergency.domain.EmergencyCall;
import com.maraberto.emergency.domain.EmergencyCallStatus;
import com.maraberto.emergency.infra.EmergencyCallRepository;
import com.maraberto.emergency.infra.EmergencyDispatchRepository;
import com.maraberto.emergency.infra.EmergencyOutboxEventRepository;
import com.maraberto.occurrences.infra.OccurrenceRepository;
import com.maraberto.support.EmergencyTestData;
import com.maraberto.support.PostgisIntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

@SpringBootTest(properties = {
        "maraberto.emergency.outbox.sweep-interval=PT1H",
        "maraberto.emergency.outbox.sweep-initial-delay=PT1H",
        "maraberto.observability.synthetic-probe.enabled=false"
})
class SyntheticSosProbeTests extends PostgisIntegrationTest {

    @Autowired
    private EmergencyCallRepository callRepository;

    @Autowired
    private EmergencyDispatchRepository dispatchRepository;

    @Autowired
    private EmergencyOutboxEventRepository outboxRepository;

    @Autowired
    private com.maraberto.emergency.application.EmergencyOutboxSerializer outboxSerializer;

    @Autowired
    private com.maraberto.shared.security.crypto.SensitiveDataProtector sensitiveDataProtector;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private EmergencyOutboxPublisher outboxPublisher;

    @Autowired
    private DispatchService dispatchService;

    @Autowired
    private OccurrenceRepository occurrenceRepository;

    @BeforeEach
    void cleanState() {
        EmergencyTestData.clearDispatchState(jdbcTemplate);
    }

    @Test
    void rejectsEnabledProbeWithoutRecipients() {
        SyntheticProbeProperties invalidProps = new SyntheticProbeProperties(
                true, Duration.ofMinutes(1), Duration.ofSeconds(5), false,
                List.of(), -10.985, -37.048, Duration.ofDays(1));
        SyntheticSosProbe probe = new SyntheticSosProbe(
                invalidProps, callRepository, dispatchRepository, outboxRepository,
                outboxSerializer, sensitiveDataProtector, eventPublisher,
                jdbcTemplate, transactionManager, meterRegistry);

        assertThatThrownBy(() -> {
            var method = SyntheticSosProbe.class.getDeclaredMethod("validateAndRegisterMetrics");
            method.setAccessible(true);
            try {
                method.invoke(probe);
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw e.getCause();
            }
        }).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void syntheticProbeIsIsolatedFromConsoleOccurrencesAndBusinessNotifyMetric() throws Exception {
        UUID probeUserId = EmergencyTestData.createOperator(jdbcTemplate, "LIFEGUARD");
        SyntheticProbeProperties props = new SyntheticProbeProperties(
                true, Duration.ofMinutes(1), Duration.ofSeconds(5), false,
                List.of(probeUserId), -10.985, -37.048, Duration.ofDays(1));

        SyntheticSosProbe probe = new SyntheticSosProbe(
                props, callRepository, dispatchRepository, outboxRepository,
                outboxSerializer, sensitiveDataProtector, eventPublisher,
                jdbcTemplate, transactionManager, meterRegistry);
        var initMethod = SyntheticSosProbe.class.getDeclaredMethod("validateAndRegisterMetrics");
        initMethod.setAccessible(true);
        initMethod.invoke(probe);

        double notifyCountBefore = meterRegistry.get("sos.time.to.notify").timer().count();

        probe.runProbe();
        outboxPublisher.publishPending();

        List<EmergencyCall> calls = callRepository.findAll();
        assertThat(calls).hasSize(1);
        EmergencyCall call = calls.getFirst();
        assertThat(call.isSynthetic()).isTrue();
        assertThat(call.getCorrelationId()).startsWith("probe:");
        assertThat(call.getNextEscalationAt()).isNull();

        // Excluído da lista do console operacional
        assertThat(dispatchService.openCalls(probeUserId)).isEmpty();

        // ACK sintético não abre ocorrência nem contamina sos_time_to_notify_seconds
        dispatchService.acknowledge(call.getId(), probeUserId);
        assertThat(dispatchService.assignedCalls(probeUserId)).isEmpty();
        assertThat(occurrenceRepository.openFromAcknowledgedCall(call.getId())).isZero();

        double notifyCountAfter = meterRegistry.get("sos.time.to.notify").timer().count();
        assertThat(notifyCountAfter).isEqualTo(notifyCountBefore);

        // Expurgo remove chamado sintético antigo
        jdbcTemplate.update(
                "UPDATE emergency_calls SET created_at = NOW() - INTERVAL '2 days' WHERE id = ?",
                call.getId());
        SyntheticSosProbeCleanupJob cleanupJob = new SyntheticSosProbeCleanupJob(jdbcTemplate, props);
        cleanupJob.purgeSyntheticCalls();

        assertThat(callRepository.findById(call.getId())).isEmpty();
        Integer remainingOutbox = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM emergency_outbox_events WHERE aggregate_id = ?",
                Integer.class, call.getId());
        assertThat(remainingOutbox).isZero();
    }
}
