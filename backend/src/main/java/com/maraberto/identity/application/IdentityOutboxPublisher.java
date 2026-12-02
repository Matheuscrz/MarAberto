package com.maraberto.identity.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maraberto.identity.api.EmailDispatchMessage;
import com.maraberto.identity.api.EmailDispatchPort;
import com.maraberto.shared.security.crypto.SensitiveDataProtector;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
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
 * Publicador da Transactional Outbox de e-mails do módulo {@code identity}.
 *
 * <p>Reivindica eventos {@code PENDING} com {@code FOR UPDATE SKIP LOCKED} e
 * lease {@code claimed_at}, decifra o payload e despacha via {@link EmailDispatchPort}
 * (RabbitMQ Stream ou envio direto quando o broker está desligado).
 */
@Service
public class IdentityOutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(IdentityOutboxPublisher.class);
    private static final int MAX_ERROR_LENGTH = 200;

    private static final String CLAIM_BATCH_SQL = """
            WITH pending AS (
                SELECT id FROM identity_outbox_events
                WHERE status = 'PENDING'
                  AND (claimed_at IS NULL
                       OR claimed_at < NOW() - make_interval(secs => :leaseSeconds))
                ORDER BY occurred_at
                LIMIT :batchSize
                FOR UPDATE SKIP LOCKED
            )
            UPDATE identity_outbox_events e
            SET claimed_at = NOW()
            FROM pending
            WHERE e.id = pending.id
            RETURNING e.id, e.event_type, e.payload, e.attempts
            """;

    private static final String CLAIM_ONE_SQL = """
            WITH pending AS (
                SELECT id FROM identity_outbox_events
                WHERE id = :id
                  AND status = 'PENDING'
                  AND (claimed_at IS NULL
                       OR claimed_at < NOW() - make_interval(secs => :leaseSeconds))
                FOR UPDATE SKIP LOCKED
            )
            UPDATE identity_outbox_events e
            SET claimed_at = NOW()
            FROM pending
            WHERE e.id = pending.id
            RETURNING e.id, e.event_type, e.payload, e.attempts
            """;

    private static final String MARK_PUBLISHED_SQL = """
            UPDATE identity_outbox_events
            SET status = 'PUBLISHED', published_at = NOW(), claimed_at = NULL, last_error = NULL
            WHERE id = :id
            """;

    private static final String MARK_RETRY_SQL = """
            UPDATE identity_outbox_events
            SET attempts = :attempts,
                status = :status,
                last_error = :lastError,
                claimed_at = NULL
            WHERE id = :id
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final TransactionTemplate shortTx;
    private final ObjectMapper objectMapper;
    private final SensitiveDataProtector protector;
    private final EmailDispatchPort emailDispatchPort;
    private final int batchSize;
    private final int maxAttempts;
    private final int leaseSeconds;
    private final ExecutorService asyncPublisher = Executors.newVirtualThreadPerTaskExecutor();

    public IdentityOutboxPublisher(
            NamedParameterJdbcTemplate jdbc,
            PlatformTransactionManager txManager,
            ObjectMapper objectMapper,
            SensitiveDataProtector protector,
            EmailDispatchPort emailDispatchPort,
            @Value("${maraberto.identity.outbox.batch-size:20}") int batchSize,
            @Value("${maraberto.identity.outbox.max-attempts:10}") int maxAttempts,
            @Value("${maraberto.identity.outbox.claim-lease:PT30S}") Duration claimLease) {
        this.jdbc = jdbc;
        this.shortTx = new TransactionTemplate(txManager);
        this.shortTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.objectMapper = objectMapper;
        this.protector = protector;
        this.emailDispatchPort = emailDispatchPort;
        this.batchSize = batchSize;
        this.maxAttempts = maxAttempts;
        this.leaseSeconds = Math.max(1, Math.toIntExact(claimLease.toSeconds()));
    }

    @PreDestroy
    void shutdown() {
        asyncPublisher.close();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onEventQueued(IdentityOutboxEventQueued queued) {
        try {
            asyncPublisher.execute(() -> publishById(queued.eventId()));
        } catch (RejectedExecutionException rejected) {
            log.debug("Executor da outbox de identidade encerrado; sweeper reenviará {}", queued.eventId());
        }
    }

    public void publishById(UUID eventId) {
        ClaimedEvent claimed = shortTx.execute(status -> claimOne(eventId));
        if (claimed != null) {
            deliver(claimed);
        }
    }

    public void publishPending() {
        while (true) {
            List<ClaimedEvent> batch = shortTx.execute(status -> claimBatch());
            if (batch == null || batch.isEmpty()) {
                return;
            }
            for (ClaimedEvent event : batch) {
                deliver(event);
            }
            if (batch.size() < batchSize) {
                return;
            }
        }
    }

    private ClaimedEvent claimOne(UUID eventId) {
        List<ClaimedEvent> rows = jdbc.query(
                CLAIM_ONE_SQL,
                new MapSqlParameterSource()
                        .addValue("id", eventId)
                        .addValue("leaseSeconds", leaseSeconds),
                (rs, rowNum) -> new ClaimedEvent(
                        rs.getObject("id", UUID.class),
                        rs.getString("event_type"),
                        rs.getString("payload"),
                        rs.getInt("attempts")));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<ClaimedEvent> claimBatch() {
        return jdbc.query(
                CLAIM_BATCH_SQL,
                new MapSqlParameterSource()
                        .addValue("batchSize", batchSize)
                        .addValue("leaseSeconds", leaseSeconds),
                (rs, rowNum) -> new ClaimedEvent(
                        rs.getObject("id", UUID.class),
                        rs.getString("event_type"),
                        rs.getString("payload"),
                        rs.getInt("attempts")));
    }

    private void deliver(ClaimedEvent event) {
        try {
            String plaintext = protector.decrypt(event.payload(), SensitiveDataProtector.AAD_IDENTITY_OUTBOX);
            EmailDispatchMessage message = objectMapper.readValue(plaintext, EmailDispatchMessage.class);
            emailDispatchPort.dispatch(message);
            shortTx.executeWithoutResult(status -> jdbc.update(
                    MARK_PUBLISHED_SQL,
                    new MapSqlParameterSource("id", event.id())));
        } catch (RuntimeException | JsonProcessingException exception) {
            int nextAttempts = event.attempts() + 1;
            String nextStatus = nextAttempts >= maxAttempts ? "FAILED" : "PENDING";
            String errorName = exception.getClass().getSimpleName();
            if (errorName.length() > MAX_ERROR_LENGTH) {
                errorName = errorName.substring(0, MAX_ERROR_LENGTH);
            }
            String finalError = errorName;
            shortTx.executeWithoutResult(status -> jdbc.update(
                    MARK_RETRY_SQL,
                    new MapSqlParameterSource()
                            .addValue("id", event.id())
                            .addValue("attempts", nextAttempts)
                            .addValue("status", nextStatus)
                            .addValue("lastError", finalError)));
            log.warn("Falha ao despachar evento da outbox de identidade (id={}, attempt={}, status={}): {}",
                    event.id(), nextAttempts, nextStatus, finalError);
        }
    }

    private record ClaimedEvent(UUID id, String eventType, String payload, int attempts) {
    }
}
