package com.maraberto.identity.application;

import com.maraberto.audit.api.AuditActions;
import com.maraberto.audit.api.AuditEvent;
import com.maraberto.audit.api.AuditTrail;
import com.maraberto.identity.domain.MfaTrustedDevice;
import com.maraberto.identity.infra.MfaTrustedDeviceRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gestão de dispositivos confiáveis para reduzir a frequência do desafio MFA
 * em aparelhos reconhecidos do operador.
 */
@Service
public class TrustedDeviceService {

    private static final int TOKEN_BYTES = 32;
    private static final int MAX_USER_AGENT_LENGTH = 160;

    private final MfaTrustedDeviceRepository repository;
    private final AuditTrail auditTrail;
    private final Duration ttl;
    private final SecureRandom random = new SecureRandom();

    public TrustedDeviceService(
            MfaTrustedDeviceRepository repository,
            AuditTrail auditTrail,
            @Value("${maraberto.identity.mfa-trusted-device-ttl:P30D}") Duration ttl) {
        this.repository = repository;
        this.auditTrail = auditTrail;
        this.ttl = ttl;
    }

    public Duration getTtl() {
        return ttl;
    }

    @Transactional
    public IssuedTrustedDevice trustDevice(UUID userId, RequestMetadata metadata) {
        byte[] raw = new byte[TOKEN_BYTES];
        random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        Instant now = Instant.now();
        Instant expiresAt = now.plus(ttl);
        String ua = summarizeUserAgent(metadata == null ? null : metadata.userAgent());
        repository.save(new MfaTrustedDevice(
                UUID.randomUUID(), userId, sha256(token), ua, expiresAt, now));

        auditTrail.record(AuditEvent.of(
                        userId,
                        AuditActions.MFA_TRUSTED_DEVICE_ADDED,
                        "USER",
                        userId,
                        Map.of("ttlDays", ttl.toDays()))
                .withIpAddress(metadata == null ? null : metadata.ipAddress()));

        return new IssuedTrustedDevice(token, expiresAt);
    }

    @Transactional
    public boolean isTrusted(UUID userId, String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return false;
        }
        Instant now = Instant.now();
        return repository.findByTokenHash(sha256(rawToken.trim()))
                .filter(device -> device.isValidFor(userId, now))
                .map(device -> {
                    device.touch(now);
                    repository.save(device);
                    return true;
                })
                .orElse(false);
    }

    @Transactional
    public void revokeAllForUser(UUID userId, boolean recordAudit, RequestMetadata metadata) {
        int revoked = repository.revokeAllForUser(userId, Instant.now());
        if (recordAudit && revoked > 0) {
            auditTrail.record(AuditEvent.of(
                            userId,
                            AuditActions.MFA_TRUSTED_DEVICES_REVOKED,
                            "USER",
                            userId,
                            Map.of("revokedCount", revoked))
                    .withIpAddress(metadata == null ? null : metadata.ipAddress()));
        }
    }

    private static String summarizeUserAgent(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return null;
        }
        String clean = userAgent.trim();
        return clean.length() <= MAX_USER_AGENT_LENGTH
                ? clean
                : clean.substring(0, MAX_USER_AGENT_LENGTH);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 indisponível", exception);
        }
    }

    public record IssuedTrustedDevice(String token, Instant expiresAt) {
    }
}
