package com.maraberto.emergency.application;

import com.maraberto.emergency.domain.EmergencyCall;
import com.maraberto.emergency.domain.EmergencyCallStatus;
import com.maraberto.emergency.domain.EmergencyDispatch;
import com.maraberto.emergency.domain.EmergencyDispatchStatus;
import com.maraberto.emergency.domain.EmergencyOutboxEvent;
import com.maraberto.emergency.infra.EmergencyCallRepository;
import com.maraberto.emergency.infra.EmergencyDispatchRepository;
import com.maraberto.emergency.infra.EmergencyOutboxEventRepository;
import com.maraberto.shared.observability.CorrelationContext;
import com.maraberto.shared.security.crypto.SensitiveDataProtector;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sonda sintética isolada do SOS (ADR-032).
 *
 * <p>Executa periodicamente um ciclo controlado com {@code synthetic = true}
 * para os destinatários de probe configurados, sem escalonamento para
 * operadores reais e sem abrir ocorrência.
 */
@Component
public class SyntheticSosProbe {

    private static final Logger log = LoggerFactory.getLogger(SyntheticSosProbe.class);
    private static final long POLL_INTERVAL_MS = 250L;

    private final SyntheticProbeProperties properties;
    private final EmergencyCallRepository callRepository;
    private final EmergencyDispatchRepository dispatchRepository;
    private final EmergencyOutboxEventRepository outboxRepository;
    private final EmergencyOutboxSerializer outboxSerializer;
    private final SensitiveDataProtector sensitiveDataProtector;
    private final ApplicationEventPublisher eventPublisher;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactionTemplate;
    private final MeterRegistry registry;
    private final AtomicLong lastSuccessEpochSeconds = new AtomicLong(0L);
    private Timer durationTimer;

    public SyntheticSosProbe(
            SyntheticProbeProperties properties,
            EmergencyCallRepository callRepository,
            EmergencyDispatchRepository dispatchRepository,
            EmergencyOutboxEventRepository outboxRepository,
            EmergencyOutboxSerializer outboxSerializer,
            SensitiveDataProtector sensitiveDataProtector,
            ApplicationEventPublisher eventPublisher,
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            MeterRegistry registry) {
        this.properties = properties;
        this.callRepository = callRepository;
        this.dispatchRepository = dispatchRepository;
        this.outboxRepository = outboxRepository;
        this.outboxSerializer = outboxSerializer;
        this.sensitiveDataProtector = sensitiveDataProtector;
        this.eventPublisher = eventPublisher;
        this.jdbc = jdbc;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.registry = registry;
    }

    @PostConstruct
    void validateAndRegisterMetrics() {
        if (!properties.enabled()) {
            return;
        }
        if (properties.recipientUserIds().isEmpty()) {
            throw new IllegalStateException(
                    "maraberto.observability.synthetic-probe.enabled=true exige "
                            + "maraberto.observability.synthetic-probe.recipient-user-ids configurado");
        }
        this.durationTimer = Timer.builder("synthetic.sos.probe.duration")
                .description("Duração da sonda sintética do SOS até publicação/ACK")
                .register(registry);
        Gauge.builder("synthetic.sos.probe.last.success.timestamp.seconds",
                        lastSuccessEpochSeconds, AtomicLong::doubleValue)
                .description("Epoch UTC em segundos da última execução bem-sucedida da sonda")
                .register(registry);
    }

    @Scheduled(
            fixedDelayString = "${maraberto.observability.synthetic-probe.interval:PT1M}",
            initialDelayString = "${maraberto.observability.synthetic-probe.initial-delay:PT30S}")
    public void runProbe() {
        if (!properties.enabled()) {
            return;
        }
        if (properties.recipientUserIds().isEmpty()) {
            recordFailure("no_recipients");
            return;
        }

        String correlationId = "probe:" + UUID.randomUUID();
        Instant startedAt = Instant.now();
        try (CorrelationContext.Scope scope = CorrelationContext.jobScope("synthetic-sos-probe")) {
            scope.put(CorrelationContext.CORRELATION_ID, correlationId)
                    .put(CorrelationContext.STAGE, "probe")
                    .put(CorrelationContext.CATEGORY, "sos");

            UUID callId = transactionTemplate.execute(
                    status -> createSyntheticCall(correlationId, startedAt));
            if (callId == null) {
                recordFailure("error");
                return;
            }
            scope.put(CorrelationContext.CALL_ID, callId.toString());

            ProbeOutcome outcome = awaitCompletion(callId, startedAt);
            if (outcome == ProbeOutcome.SUCCESS) {
                Instant finishedAt = Instant.now();
                if (durationTimer != null) {
                    durationTimer.record(Duration.between(startedAt, finishedAt));
                }
                lastSuccessEpochSeconds.set(finishedAt.getEpochSecond());
                scope.put(CorrelationContext.OUTCOME, "success");
                log.info("Sonda sintética {} concluída com sucesso em {} ms",
                        callId, Duration.between(startedAt, finishedAt).toMillis());
                return;
            }

            String reason = outcome == ProbeOutcome.PUBLISH_TIMEOUT ? "publish_timeout" : "ack_timeout";
            recordFailure(reason);
            scope.put(CorrelationContext.OUTCOME, reason);
            log.warn("Sonda sintética {} excedeu timeout ({})", callId, reason);
        } catch (RuntimeException exception) {
            recordFailure("error");
            log.warn("Sonda sintética falhou: {}", exception.getClass().getSimpleName());
        }
    }

    private UUID createSyntheticCall(String correlationId, Instant occurredAt) {
        EmergencyCall call = new EmergencyCall();
        call.setClientRequestId(correlationId);
        call.setLatitude(properties.latitude());
        call.setLongitude(properties.longitude());
        call.setStatus(EmergencyCallStatus.DISPATCHED);
        call.setCorrelationId(correlationId);
        call.setSynthetic(true);
        call.setNextEscalationAt(null);
        EmergencyCall savedCall = callRepository.saveAndFlush(call);

        List<UUID> recipients = properties.recipientUserIds();
        for (UUID recipientUserId : recipients) {
            EmergencyDispatch dispatch = new EmergencyDispatch();
            dispatch.setEmergencyCallId(savedCall.getId());
            dispatch.setRound((short) 1);
            dispatch.setRecipientUserId(recipientUserId);
            dispatch.setPositionStale(false);
            dispatch.setStatus(EmergencyDispatchStatus.PENDING);
            EmergencyDispatch savedDispatch = dispatchRepository.save(dispatch);

            SyntheticProbeDispatched event = new SyntheticProbeDispatched(
                    savedCall.getId(),
                    savedDispatch.getId(),
                    recipientUserId,
                    1,
                    occurredAt);
            EmergencyOutboxEvent outboxEvent = new EmergencyOutboxEvent();
            outboxEvent.setAggregateId(savedCall.getId());
            outboxEvent.setCorrelationId(correlationId);
            outboxEvent.setEventType(SyntheticProbeDispatched.class.getName());
            outboxEvent.setPayload(sensitiveDataProtector.encrypt(
                    outboxSerializer.toJson(event), SensitiveDataProtector.AAD_EMERGENCY_OUTBOX));
            outboxEvent.setStatus(EmergencyOutboxEvent.OutboxStatus.PENDING);
            outboxRepository.save(outboxEvent);

            eventPublisher.publishEvent(new EmergencyOutboxEventQueued(outboxEvent.getId()));
        }
        return savedCall.getId();
    }

    private ProbeOutcome awaitCompletion(UUID callId, Instant startedAt) {
        Instant deadline = startedAt.plus(properties.timeout());
        boolean published = false;
        while (Instant.now().isBefore(deadline)) {
            published = isOutboxPublished(callId);
            if (published && (!properties.requireAck() || isCallAcknowledged(callId))) {
                return ProbeOutcome.SUCCESS;
            }
            try {
                Thread.sleep(POLL_INTERVAL_MS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return published ? ProbeOutcome.ACK_TIMEOUT : ProbeOutcome.PUBLISH_TIMEOUT;
            }
        }
        published = isOutboxPublished(callId);
        if (published && (!properties.requireAck() || isCallAcknowledged(callId))) {
            return ProbeOutcome.SUCCESS;
        }
        return published ? ProbeOutcome.ACK_TIMEOUT : ProbeOutcome.PUBLISH_TIMEOUT;
    }

    private boolean isOutboxPublished(UUID callId) {
        Integer pending = jdbc.queryForObject(
                "SELECT COUNT(*) FROM emergency_outbox_events WHERE aggregate_id = ? AND status <> 'PUBLISHED'",
                Integer.class,
                callId);
        return pending != null && pending == 0;
    }

    private boolean isCallAcknowledged(UUID callId) {
        Boolean acked = jdbc.queryForObject(
                "SELECT acknowledged_at IS NOT NULL FROM emergency_calls WHERE id = ?",
                Boolean.class,
                callId);
        return Boolean.TRUE.equals(acked);
    }

    private void recordFailure(String reason) {
        registry.counter("synthetic.sos.probe.failures", "reason", reason).increment();
    }

    private enum ProbeOutcome {
        SUCCESS,
        PUBLISH_TIMEOUT,
        ACK_TIMEOUT
    }
}
