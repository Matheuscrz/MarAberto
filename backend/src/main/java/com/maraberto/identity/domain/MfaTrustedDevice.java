package com.maraberto.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Dispositivo confiável autorizado a pular o desafio TOTP por um prazo limitado.
 *
 * <p>O token em claro vive apenas em cookie {@code HttpOnly; Secure; SameSite=Strict};
 * o banco guarda somente o hash SHA-256.
 */
@Entity
@Table(name = "mfa_trusted_devices")
public class MfaTrustedDevice {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "user_agent_summary", length = 160)
    private String userAgentSummary;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "last_used_at", nullable = false)
    private Instant lastUsedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected MfaTrustedDevice() {
    }

    public MfaTrustedDevice(
            UUID id,
            UUID userId,
            String tokenHash,
            String userAgentSummary,
            Instant expiresAt,
            Instant now) {
        this.id = Objects.requireNonNull(id);
        this.userId = Objects.requireNonNull(userId);
        this.tokenHash = Objects.requireNonNull(tokenHash);
        this.userAgentSummary = userAgentSummary;
        this.expiresAt = Objects.requireNonNull(expiresAt);
        this.lastUsedAt = Objects.requireNonNull(now);
        this.createdAt = now;
    }

    public boolean isValidFor(UUID expectedUserId, Instant now) {
        return revokedAt == null
                && userId.equals(expectedUserId)
                && expiresAt.isAfter(now);
    }

    public void touch(Instant now) {
        this.lastUsedAt = Objects.requireNonNull(now);
    }
}
