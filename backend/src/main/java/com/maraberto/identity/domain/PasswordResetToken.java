package com.maraberto.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Token de uso único para redefinição de senha via e-mail.
 *
 * <p>Apenas o hash SHA-256 é armazenado no banco; o token em claro trafega
 * exclusivamente no link enviado por e-mail.
 */
@Entity
@Table(name = "password_reset_tokens")
public class PasswordResetToken {

    public static final String PURPOSE_PASSWORD_RESET = "PASSWORD_RESET";
    public static final String PURPOSE_MFA_RECOVERY = "MFA_RECOVERY";

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "purpose", nullable = false, length = 32)
    private String purpose;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "used_at")
    private Instant usedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected PasswordResetToken() {
    }

    public PasswordResetToken(
            UUID id,
            UUID userId,
            String tokenHash,
            String purpose,
            Instant expiresAt,
            Instant createdAt) {
        this.id = Objects.requireNonNull(id);
        this.userId = Objects.requireNonNull(userId);
        this.tokenHash = Objects.requireNonNull(tokenHash);
        this.purpose = Objects.requireNonNull(purpose);
        this.expiresAt = Objects.requireNonNull(expiresAt);
        this.createdAt = Objects.requireNonNull(createdAt);
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public String getPurpose() {
        return purpose;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getUsedAt() {
        return usedAt;
    }

    public boolean isUsable(Instant now, String expectedPurpose) {
        return usedAt == null
                && expectedPurpose.equals(purpose)
                && expiresAt.isAfter(now);
    }

    public void markUsed(Instant now) {
        this.usedAt = Objects.requireNonNull(now);
    }
}
