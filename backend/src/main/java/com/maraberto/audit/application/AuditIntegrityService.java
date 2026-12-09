package com.maraberto.audit.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maraberto.audit.api.AuditIntegrityView;
import com.maraberto.audit.domain.AuditHashChain;
import com.maraberto.shared.observability.CorrelationContext;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Confere o encadeamento de hashes da trilha.
 *
 * <p>Percorre a cadeia em ordem de escrita com cursor server-side ({@code fetchSize = 500})
 * dentro de transação somente leitura, evitando carregar a tabela inteira em memória.
 * Divergência em {@code prev_hash} ou {@code hash} interrompe imediatamente e aponta a
 * primeira linha adulterada (ou removida).
 */
@Service
public class AuditIntegrityService {

    private static final Logger log = LoggerFactory.getLogger(AuditIntegrityService.class);
    private static final int FETCH_SIZE = 500;

    private static final String VERIFY_SQL = """
            SELECT id,
                   occurred_at,
                   actor_id,
                   actor_role,
                   action,
                   entity_type,
                   entity_id,
                   trace_id,
                   ip_bidx,
                   detail::text AS detail,
                   prev_hash,
                   hash
              FROM audit_log
             ORDER BY id ASC
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public AuditIntegrityService(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public AuditIntegrityView verify() {
        return jdbc.query(
                connection -> {
                    PreparedStatement ps = connection.prepareStatement(
                            VERIFY_SQL,
                            ResultSet.TYPE_FORWARD_ONLY,
                            ResultSet.CONCUR_READ_ONLY);
                    ps.setFetchSize(FETCH_SIZE);
                    return ps;
                },
                rs -> {
                    String expectedPrev = AuditHashChain.GENESIS;
                    long checked = 0;
                    while (rs.next()) {
                        Row row = map(rs);
                        if (!expectedPrev.equals(row.prevHash())) {
                            logIntegrityViolation(row.id(), "prev_hash_mismatch");
                            return new AuditIntegrityView(checked, false, row.id());
                        }
                        String canonical = AuditHashChain.canonical(
                                row.occurredAt(),
                                row.actorId(),
                                row.actorRole(),
                                row.action(),
                                row.entityType(),
                                row.entityId(),
                                row.traceId(),
                                row.ipBidx(),
                                row.detail());
                        String recalculated = AuditHashChain.hash(row.prevHash(), canonical);
                        if (!recalculated.equals(row.hash())) {
                            logIntegrityViolation(row.id(), "hash_mismatch");
                            return new AuditIntegrityView(checked, false, row.id());
                        }
                        expectedPrev = row.hash();
                        checked += 1;
                    }
                    try (CorrelationContext.Scope scope = CorrelationContext.scope()
                            .put(CorrelationContext.CATEGORY, "audit")
                            .put(CorrelationContext.STAGE, "audit_verify")
                            .put(CorrelationContext.OUTCOME, "verified")) {
                        log.info("Audit chain verified: checked={} valid=true", checked);
                    }
                    return new AuditIntegrityView(checked, true, null);
                });
    }

    private static void logIntegrityViolation(long rowId, String reason) {
        try (CorrelationContext.Scope scope = CorrelationContext.scope()
                .put(CorrelationContext.CATEGORY, "audit")
                .put(CorrelationContext.STAGE, "audit_verify")
                .put(CorrelationContext.OUTCOME, reason)) {
            log.error("Audit chain integrity violation at row id={} reason={}", rowId, reason);
        }
    }

    private Row map(ResultSet rs) throws SQLException {
        return new Row(
                rs.getLong("id"),
                rs.getObject("occurred_at", java.time.OffsetDateTime.class).toInstant(),
                rs.getObject("actor_id", UUID.class),
                rs.getString("actor_role"),
                rs.getString("action"),
                rs.getString("entity_type"),
                rs.getString("entity_id"),
                rs.getString("trace_id"),
                rs.getString("ip_bidx"),
                rs.getString("detail"),
                rs.getString("prev_hash"),
                rs.getString("hash"));
    }

    private record Row(
            long id,
            Instant occurredAt,
            UUID actorId,
            String actorRole,
            String action,
            String entityType,
            String entityId,
            String traceId,
            String ipBidx,
            String detail,
            String prevHash,
            String hash) {
    }
}
