package com.maraberto.identity.infra;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Expurgo periódico de tabelas transientes de identidade para evitar bloat
 * de tabelas e índices ({@code auth_sessions}, {@code password_reset_tokens},
 * {@code mfa_trusted_devices} e {@code identity_outbox_events}).
 */
@Component
public class IdentityMaintenanceJob {

    private static final Logger log = LoggerFactory.getLogger(IdentityMaintenanceJob.class);

    private final JdbcTemplate jdbc;
    private final Duration sessionRetention;
    private final Duration tokenRetention;
    private final Duration outboxRetention;

    public IdentityMaintenanceJob(
            JdbcTemplate jdbc,
            @Value("${maraberto.identity.maintenance.session-retention:P30D}") Duration sessionRetention,
            @Value("${maraberto.identity.maintenance.token-retention:P7D}") Duration tokenRetention,
            @Value("${maraberto.identity.maintenance.outbox-retention:P7D}") Duration outboxRetention) {
        this.jdbc = jdbc;
        this.sessionRetention = sessionRetention;
        this.tokenRetention = tokenRetention;
        this.outboxRetention = outboxRetention;
    }

    @Scheduled(
            fixedDelayString = "${maraberto.identity.maintenance.interval:PT6H}",
            initialDelayString = "${maraberto.identity.maintenance.initial-delay:PT15M}")
    @Transactional
    public void purgeExpired() {
        Boolean acquired = jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(730101)", Boolean.class);
        if (!Boolean.TRUE.equals(acquired)) {
            return;
        }
        Instant now = Instant.now();
        Timestamp sessionCutoff = Timestamp.from(now.minus(sessionRetention));
        Timestamp tokenCutoff = Timestamp.from(now.minus(tokenRetention));
        Timestamp outboxCutoff = Timestamp.from(now.minus(outboxRetention));

        int sessions = jdbc.update("""
                DELETE FROM auth_sessions
                 WHERE (revoked_at IS NOT NULL AND revoked_at < ?)
                    OR expires_at < ?
                """, sessionCutoff, sessionCutoff);

        int resetTokens = jdbc.update("""
                DELETE FROM password_reset_tokens
                 WHERE expires_at < ?
                """, tokenCutoff);

        int trustedDevices = jdbc.update("""
                DELETE FROM mfa_trusted_devices
                 WHERE (revoked_at IS NOT NULL AND revoked_at < ?)
                    OR expires_at < ?
                """, sessionCutoff, sessionCutoff);

        int outbox = jdbc.update("""
                DELETE FROM identity_outbox_events
                 WHERE status = 'PUBLISHED'
                   AND published_at IS NOT NULL
                   AND published_at < ?
                """, outboxCutoff);

        if (sessions + resetTokens + trustedDevices + outbox > 0) {
            log.info(
                    "Expurgo periódico de identidade concluído: sessions={}, resetTokens={}, trustedDevices={}, outbox={}",
                    sessions, resetTokens, trustedDevices, outbox);
        }
    }
}
