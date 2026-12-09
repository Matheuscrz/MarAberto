package com.maraberto.emergency.application;

import com.maraberto.emergency.api.EmergencyCallDispatched;
import com.maraberto.emergency.api.EmergencyCallNotification;
import com.maraberto.realtime.api.SosNotifierPort;
import com.maraberto.shared.observability.CorrelationContext;
import com.maraberto.shared.security.crypto.SensitiveDataProtector;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publicador da outbox do SOS.
 *
 * <p>A publicação acontece <strong>fora</strong> da transação que reivindica as
 * linhas: reivindicar (transação curta) → publicar → marcar o resultado em outra
 * transação curta. Um broker lento não segura locks de linhas da outbox. A
 * reivindicação usa um <em>lease</em> ({@code claimed_at}), então uma instância
 * que cai no meio do caminho tem o evento reassumido pelo sweep.
 *
 * <p>A entrega é <em>at-least-once</em>: o console precisa descartar duplicata
 * por {@code dispatchId}. Cada evento carrega a lista de destinatários já
 * resolvida pelo banco (ADR-018) — o publicador não decide nada.
 */
@Service
public class EmergencyOutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(EmergencyOutboxPublisher.class);
    private static final int MAX_ERROR_LENGTH = 200;

    private static final String CLAIM_BATCH_SQL = """
            WITH pending AS (
                SELECT id FROM emergency_outbox_events
                WHERE status = 'PENDING'
                  AND (claimed_at IS NULL
                       OR claimed_at < NOW() - make_interval(secs => :leaseSeconds))
                ORDER BY occurred_at
                LIMIT :batchSize
                FOR UPDATE SKIP LOCKED
            )
            UPDATE emergency_outbox_events e
            SET claimed_at = NOW()
            FROM pending
            WHERE e.id = pending.id
            RETURNING e.id, e.event_type, e.payload, e.attempts, e.correlation_id, e.aggregate_id
            """;

    private static final String CLAIM_ONE_SQL = """
            WITH pending AS (
                SELECT id FROM emergency_outbox_events
                WHERE id = :id
                  AND status = 'PENDING'
                  AND (claimed_at IS NULL
                       OR claimed_at < NOW() - make_interval(secs => :leaseSeconds))
                FOR UPDATE SKIP LOCKED
            )
            UPDATE emergency_outbox_events e
            SET claimed_at = NOW()
            FROM pending
            WHERE e.id = pending.id
            RETURNING e.id, e.event_type, e.payload, e.attempts, e.correlation_id, e.aggregate_id
            """;

    private static final String RECORD_SUCCESS_SQL = """
            UPDATE emergency_outbox_events
            SET status = 'PUBLISHED', published_at = :publishedAt,
                last_error = NULL, claimed_at = NULL
            WHERE id = :id
            """;

    private static final String RECORD_FAILURE_SQL = """
            UPDATE emergency_outbox_events
            SET status = :status, attempts = :attempts,
                last_error = :lastError, claimed_at = NULL
            WHERE id = :id
            """;

    private static final String MARK_DISPATCH_NOTIFIED_SQL = """
            UPDATE emergency_dispatches
            SET status = 'NOTIFIED', notified_at = :notifiedAt, updated_at = :notifiedAt
            WHERE id = :id AND status = 'PENDING'
            """;

    private static final String DELIVERY_PENDING_SQL = """
            UPDATE emergency_dispatches
            SET status = 'PENDING', notified_at = NULL
            WHERE id = :id AND status = 'NOTIFIED'
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final SosNotifierPort sosNotifier;
    private final EmergencyOutboxSerializer serializer;
    private final SensitiveDataProtector sensitiveDataProtector;
    private final SosMetrics sosMetrics;
    private final TransactionTemplate transactionTemplate;
    private final int batchSize;
    private final int maxAttempts;
    private final int leaseSeconds;
    private final boolean asyncDispatch;
    private final ExecutorService immediatePublishExecutor = Executors.newVirtualThreadPerTaskExecutor();
    /** Limita concorrência do dispatch imediato para não saturar o pool JDBC em picos de SOS. */
    private final Semaphore immediatePublishPermits = new Semaphore(16);

    public EmergencyOutboxPublisher(
            NamedParameterJdbcTemplate jdbc,
            SosNotifierPort sosNotifier,
            EmergencyOutboxSerializer serializer,
            SensitiveDataProtector sensitiveDataProtector,
            SosMetrics sosMetrics,
            PlatformTransactionManager transactionManager,
            @Value("${maraberto.emergency.outbox.batch-size:50}") int batchSize,
            @Value("${maraberto.emergency.outbox.max-attempts:120}") int maxAttempts,
            @Value("${maraberto.emergency.outbox.claim-lease:PT30S}") Duration claimLease,
            @Value("${maraberto.emergency.outbox.async-dispatch:true}") boolean asyncDispatch) {
        this.jdbc = jdbc;
        this.sosNotifier = sosNotifier;
        this.serializer = serializer;
        this.sensitiveDataProtector = sensitiveDataProtector;
        this.sosMetrics = sosMetrics;
        // REQUIRES_NEW é obrigatório: o listener AFTER_COMMIT ainda tem os
        // recursos da transação original ligados à thread.
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.batchSize = batchSize;
        this.maxAttempts = maxAttempts;
        this.leaseSeconds = Math.max(1, Math.toIntExact(claimLease.toSeconds()));
        this.asyncDispatch = asyncDispatch;
    }

    @PreDestroy
    void shutdown() {
        immediatePublishExecutor.shutdownNow();
    }

    /**
     * Publica um lote de eventos pendentes. Retorna quantos foram reivindicados.
     */
    public int publishPending() {
        List<PendingEvent> events = transactionTemplate.execute(
                status -> claim(CLAIM_BATCH_SQL, new MapSqlParameterSource()
                        .addValue("batchSize", batchSize)
                        .addValue("leaseSeconds", leaseSeconds)));
        if (events == null || events.isEmpty()) {
            return 0;
        }
        events.forEach(this::publishOutsideTransaction);
        return events.size();
    }

    /**
     * Reação imediata ao commit do SOS. Por padrão executa em Virtual Thread
     * para nunca adicionar latência de broker à resposta HTTP do SOS quando o
     * RabbitMQ está lento ou indisponível; em caso de falha, o evento continua
     * {@code PENDING} no banco e o sweep reenvia.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOutboxEventQueued(EmergencyOutboxEventQueued queued) {
        if (!asyncDispatch) {
            claimAndPublish(queued.outboxEventId());
            return;
        }
        try {
            immediatePublishExecutor.execute(() -> {
                if (!immediatePublishPermits.tryAcquire()) {
                    // Pool de dispatch imediato ocupado sob pico; o sweeper processará em lote.
                    return;
                }
                try {
                    claimAndPublish(queued.outboxEventId());
                } finally {
                    immediatePublishPermits.release();
                }
            });
        } catch (RejectedExecutionException exception) {
            log.debug("Executor de publicação imediata encerrado para evento {}; sweep assumirá",
                    queued.outboxEventId());
        }
    }

    private void claimAndPublish(UUID outboxEventId) {
        try {
            List<PendingEvent> claimed = transactionTemplate.execute(
                    status -> claim(CLAIM_ONE_SQL, new MapSqlParameterSource()
                            .addValue("id", outboxEventId)
                            .addValue("leaseSeconds", leaseSeconds)));
            if (claimed != null) {
                claimed.forEach(this::publishOutsideTransaction);
            }
        } catch (RuntimeException exception) {
            // O evento continua PENDING até o lease expirar; o sweep repete.
            // Nada de PII no log.
            log.warn("Publicação imediata do evento {} falhou; o sweep da outbox vai repetir: {}",
                    outboxEventId, exception.getClass().getSimpleName());
        }
    }

    private List<PendingEvent> claim(String sql, MapSqlParameterSource parameters) {
        return jdbc.query(sql, parameters, (resultSet, rowNumber) -> new PendingEvent(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("event_type"),
                resultSet.getObject("payload", String.class),
                resultSet.getInt("attempts"),
                resultSet.getString("correlation_id"),
                resultSet.getObject("aggregate_id", UUID.class)));
    }

    private void publishOutsideTransaction(PendingEvent event) {
        // Eventos anteriores à V38 não têm correlation_id; o aggregate_id
        // (callId) é o fallback estável para não trocar de id a cada retry.
        String correlationId = event.correlationId() != null && !event.correlationId().isBlank()
                ? event.correlationId()
                : (event.aggregateId() == null
                        ? CorrelationContext.newId()
                        : event.aggregateId().toString());
        try (CorrelationContext.Scope scope = CorrelationContext.scope()
                .put(CorrelationContext.CORRELATION_ID, correlationId)
                .put(CorrelationContext.CALL_ID, event.aggregateId() == null
                        ? null
                        : event.aggregateId().toString())
                .put(CorrelationContext.OUTBOX_EVENT_ID, event.id().toString())
                .put(CorrelationContext.STAGE, "publish")
                .put(CorrelationContext.CATEGORY, "sos")) {
            Delivery delivery;
            try {
                delivery = toDelivery(event);
            } catch (RuntimeException exception) {
                scope.put(CorrelationContext.OUTCOME, "failed");
                recordFailure(event, null, exception);
                return;
            }
            scope.put(CorrelationContext.DISPATCH_ID,
                    delivery.notification().dispatchId() == null
                            ? null
                            : delivery.notification().dispatchId().toString());

            try {
                sosNotifier.send(delivery.recipientUserId(), delivery.notification());
                transactionTemplate.executeWithoutResult(status -> recordSuccess(delivery));
                scope.put(CorrelationContext.OUTCOME, "published");
                log.info("Evento {} do SOS publicado (dispatch {})",
                        delivery.eventId(), delivery.notification().dispatchId());
            } catch (RuntimeException exception) {
                scope.put(CorrelationContext.OUTCOME, "failed");
                recordFailure(event, delivery, exception);
            }
        }
    }

    private void recordSuccess(Delivery delivery) {
        Instant now = Instant.now();
        Instant occurredAt = delivery.notification().occurredAt();
        if (occurredAt != null && !delivery.synthetic()) {
            sosMetrics.timeToNotify(Duration.between(occurredAt, now));
        }
        // O driver não infere Instant em parâmetro de JDBC; OffsetDateTime vira
        // TIMESTAMPTZ sem depender do timezone da sessão.
        OffsetDateTime timestamp = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        jdbc.update(RECORD_SUCCESS_SQL, new MapSqlParameterSource()
                .addValue("id", delivery.eventId())
                .addValue("publishedAt", timestamp));
        jdbc.update(MARK_DISPATCH_NOTIFIED_SQL, new MapSqlParameterSource()
                .addValue("id", delivery.notification().dispatchId())
                .addValue("notifiedAt", timestamp));
    }

    private void recordFailure(PendingEvent event, Delivery delivery, RuntimeException exception) {
        int attempts = event.attempts() + 1;
        String nextStatus = attempts >= maxAttempts ? "FAILED" : "PENDING";
        log.warn("Falha ao publicar o evento {} da outbox do SOS (tentativa {}/{}): {}",
                event.id(), attempts, maxAttempts, exception.getClass().getSimpleName());
        try {
            transactionTemplate.executeWithoutResult(transactionStatus -> {
                jdbc.update(RECORD_FAILURE_SQL, new MapSqlParameterSource()
                        .addValue("id", event.id())
                        .addValue("status", nextStatus)
                        .addValue("attempts", attempts)
                        .addValue("lastError", truncate(exception.getClass().getSimpleName())));
                if (delivery != null) {
                    // O aviso não saiu: o despacho volta a PENDING e pode ser
                    // reenviado pelo sweep sem depender do estado de NOTIFIED.
                    jdbc.update(DELIVERY_PENDING_SQL, new MapSqlParameterSource()
                            .addValue("id", delivery.notification().dispatchId()));
                }
            });
        } catch (RuntimeException recordingFailure) {
            log.warn("Não foi possível registrar a falha do evento {} da outbox: {}",
                    event.id(), recordingFailure.getClass().getSimpleName());
        }
    }

    private Delivery toDelivery(PendingEvent event) {
        if (EmergencyCallDispatched.class.getName().equals(event.eventType())) {
            String json = sensitiveDataProtector.decrypt(
                    event.payload(), SensitiveDataProtector.AAD_EMERGENCY_OUTBOX);
            EmergencyCallDispatched dispatched = serializer.fromJson(json, EmergencyCallDispatched.class);
            EmergencyCallNotification notification = new EmergencyCallNotification(
                    dispatched.callId(),
                    dispatched.dispatchId(),
                    dispatched.round(),
                    "DISPATCHED",
                    dispatched.occurredAt());
            return new Delivery(event.id(), dispatched.recipientUserId(), notification, false);
        }
        if (SyntheticProbeDispatched.class.getName().equals(event.eventType())) {
            String json = sensitiveDataProtector.decrypt(
                    event.payload(), SensitiveDataProtector.AAD_EMERGENCY_OUTBOX);
            SyntheticProbeDispatched dispatched = serializer.fromJson(json, SyntheticProbeDispatched.class);
            EmergencyCallNotification notification = new EmergencyCallNotification(
                    dispatched.callId(),
                    dispatched.dispatchId(),
                    dispatched.round(),
                    "DISPATCHED",
                    dispatched.occurredAt());
            return new Delivery(event.id(), dispatched.recipientUserId(), notification, true);
        }
        throw new IllegalStateException("Tipo de evento não suportado pela outbox do SOS");
    }

    private static String truncate(String value) {
        return value.length() <= MAX_ERROR_LENGTH ? value : value.substring(0, MAX_ERROR_LENGTH);
    }

    private record PendingEvent(
            UUID id,
            String eventType,
            String payload,
            int attempts,
            String correlationId,
            UUID aggregateId) {
    }

    private record Delivery(
            UUID eventId,
            UUID recipientUserId,
            EmergencyCallNotification notification,
            boolean synthetic) {
    }
}
