package com.maraberto.identity.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maraberto.audit.api.AuditActions;
import com.maraberto.audit.api.AuditEvent;
import com.maraberto.audit.api.AuditTrail;
import com.maraberto.identity.domain.AccountInactiveException;
import com.maraberto.identity.domain.InvalidCredentialsException;
import com.maraberto.identity.domain.InvalidPasswordResetTokenException;
import com.maraberto.identity.domain.OperationalUser;
import com.maraberto.identity.domain.PasswordResetToken;
import com.maraberto.identity.infra.OperationalUserRepository;
import com.maraberto.identity.infra.PasswordResetTokenRepository;
import com.maraberto.identity.infra.security.JwtService;
import com.maraberto.identity.infra.security.TokenRevocationService;
import com.maraberto.identity.api.EmailDispatchMessage;
import com.maraberto.identity.api.EmailDispatchPort;
import com.maraberto.shared.security.crypto.BlindIndexer;
import com.maraberto.shared.security.crypto.SensitiveDataProtector;
import io.jsonwebtoken.JwtException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fluxo de recuperação de senha e de MFA via e-mail usando Transactional Outbox
 * e RabbitMQ Stream ({@code s.identity.email}).
 *
 * <p>Redefinir a senha via e-mail <strong>nunca</strong> desativa o MFA TOTP:
 * se o usuário tiver 2FA ativo, continuará precisando do código após a troca.
 */
@Service
public class PasswordResetService {

    private static final int TOKEN_BYTES = 32;
    private static final String INSERT_OUTBOX_SQL = """
            INSERT INTO identity_outbox_events (id, event_type, payload, status, attempts)
            VALUES (:id, :eventType, :payload, 'PENDING', 0)
            """;

    private final OperationalUserRepository users;
    private final PasswordResetTokenRepository tokens;
    private final BlindIndexer blindIndexer;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicy passwordPolicy;
    private final RefreshTokenService refreshTokenService;
    private final TokenRevocationService tokenRevocationService;
    private final TrustedDeviceService trustedDeviceService;
    private final JwtService jwtService;
    private final MfaService mfaService;
    private final EmailDispatchPort emailDispatchPort;
    private final SensitiveDataProtector protector;
    private final ObjectMapper objectMapper;
    private final NamedParameterJdbcTemplate jdbc;
    private final ApplicationEventPublisher eventPublisher;
    private final AuditTrail auditTrail;
    private final LoginIpRateLimiter ipRateLimiter;
    private final String publicBaseUrl;
    private final Duration resetTokenTtl;
    private final SecureRandom random = new SecureRandom();

    public PasswordResetService(
            OperationalUserRepository users,
            PasswordResetTokenRepository tokens,
            BlindIndexer blindIndexer,
            PasswordEncoder passwordEncoder,
            PasswordPolicy passwordPolicy,
            RefreshTokenService refreshTokenService,
            TokenRevocationService tokenRevocationService,
            TrustedDeviceService trustedDeviceService,
            JwtService jwtService,
            MfaService mfaService,
            EmailDispatchPort emailDispatchPort,
            SensitiveDataProtector protector,
            ObjectMapper objectMapper,
            NamedParameterJdbcTemplate jdbc,
            ApplicationEventPublisher eventPublisher,
            AuditTrail auditTrail,
            LoginIpRateLimiter ipRateLimiter,
            @Value("${maraberto.mail.public-base-url:http://localhost}") String publicBaseUrl,
            @Value("${maraberto.mail.reset-token-ttl:PT20M}") Duration resetTokenTtl) {
        this.users = users;
        this.tokens = tokens;
        this.blindIndexer = blindIndexer;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicy = passwordPolicy;
        this.refreshTokenService = refreshTokenService;
        this.tokenRevocationService = tokenRevocationService;
        this.trustedDeviceService = trustedDeviceService;
        this.jwtService = jwtService;
        this.mfaService = mfaService;
        this.emailDispatchPort = emailDispatchPort;
        this.protector = protector;
        this.objectMapper = objectMapper;
        this.jdbc = jdbc;
        this.eventPublisher = eventPublisher;
        this.auditTrail = auditTrail;
        this.ipRateLimiter = ipRateLimiter;
        this.publicBaseUrl = publicBaseUrl;
        this.resetTokenTtl = resetTokenTtl;
    }

    public boolean isEnabled() {
        return emailDispatchPort.isEnabled();
    }

    /**
     * Solicita o envio de link de redefinição para o e-mail informado.
     * Sempre conclui sem erro caso o e-mail não exista (anti-enumeração).
     */
    @Transactional
    public void requestReset(String rawEmail, RequestMetadata metadata) {
        checkIpLimit(metadata);
        if (!emailDispatchPort.isEnabled() || rawEmail == null || rawEmail.isBlank()) {
            return;
        }
        String normalized = rawEmail.trim().toLowerCase(Locale.ROOT);
        String emailBidx = blindIndexer.index(normalized);
        users.findByEmailBidx(emailBidx)
                .filter(OperationalUser::isActive)
                .ifPresent(user -> issueAndQueuePasswordReset(user, metadata));
    }

    /**
     * Conclui a redefinição validando política de senha, token de uso único e
     * revogando sessões anteriores, mantendo o estado de MFA intacto.
     */
    @Transactional
    public void confirmReset(String rawToken, String newPassword, RequestMetadata metadata) {
        checkIpLimit(metadata);
        passwordPolicy.validate(newPassword, null);
        if (rawToken == null || rawToken.isBlank()) {
            throw new InvalidPasswordResetTokenException();
        }
        Instant now = Instant.now();
        String tokenHash = sha256(rawToken.trim());
        PasswordResetToken resetToken = tokens.findByTokenHash(tokenHash)
                .filter(token -> token.isUsable(now, PasswordResetToken.PURPOSE_PASSWORD_RESET))
                .orElseThrow(InvalidPasswordResetTokenException::new);

        OperationalUser user = users.findById(resetToken.getUserId())
                .orElseThrow(InvalidPasswordResetTokenException::new);
        if (!user.isActive()) {
            throw new AccountInactiveException();
        }

        resetToken.markUsed(now);
        tokens.save(resetToken);

        user.definePassword(passwordEncoder.encode(newPassword), now);
        users.save(user);

        trustedDeviceService.revokeAllForUser(user.getId(), false, metadata);
        refreshTokenService.revokeAllForUser(user.getId());
        tokenRevocationService.revokeAllForUser(user.getId(), now);

        auditTrail.record(AuditEvent.of(
                        user.getId(),
                        AuditActions.PASSWORD_RESET_COMPLETED,
                        "USER",
                        user.getId(),
                        Map.of("mfaEnabled", user.isTotpEnabled()))
                .withIpAddress(metadata == null ? null : metadata.ipAddress()));
    }

    /**
     * Solicita link de recuperação de MFA por e-mail a partir de um
     * {@code challengeToken} emitido após validação da senha.
     */
    @Transactional
    public void requestMfaRecovery(String challengeToken, RequestMetadata metadata) {
        checkIpLimit(metadata);
        if (!emailDispatchPort.isEnabled() || challengeToken == null || challengeToken.isBlank()) {
            return;
        }
        UUID userId;
        try {
            userId = jwtService.validateMfaChallengeToken(challengeToken);
        } catch (JwtException | IllegalArgumentException exception) {
            throw new InvalidCredentialsException();
        }
        users.findById(userId)
                .filter(OperationalUser::isActive)
                .filter(OperationalUser::isTotpEnabled)
                .ifPresent(user -> {
                    Instant now = Instant.now();
                    String rawToken = issueToken(user.getId(), PasswordResetToken.PURPOSE_MFA_RECOVERY, now);
                    String baseUrl = publicBaseUrl.replaceAll("/+$", "");
                    String recoveryLink = baseUrl + "/recuperar-mfa?token=" + rawToken;
                    String body = greeting(user.getName()) + "\n\n"
                            + "Recebemos uma solicitação para desativar o segundo fator (MFA) da sua conta operacional no MarAberto.\n\n"
                            + "Para confirmar a recuperação, acesse o link abaixo (válido por "
                            + resetTokenTtl.toMinutes() + " minutos) e informe sua senha atual:\n"
                            + recoveryLink + "\n\n"
                            + "Após a confirmação, seu MFA será desativado e todas as sessões anteriores serão encerradas.\n"
                            + "Se você não solicitou esta alteração, troque sua senha imediatamente.\n";
                    queueEmail("MFA_RECOVERY_EMAIL", user.getEmail(), "MarAberto — Recuperação de MFA", body);

                    auditTrail.record(AuditEvent.of(
                                    user.getId(),
                                    AuditActions.MFA_RECOVERY_EMAIL_REQUESTED,
                                    "USER",
                                    user.getId(),
                                    Map.of("role", user.getRole().name()))
                            .withIpAddress(metadata == null ? null : metadata.ipAddress()));
                });
    }

    /**
     * Conclui a recuperação de MFA exigindo o token do e-mail e a senha atual.
     */
    @Transactional
    public void confirmMfaRecovery(String rawToken, String currentPassword, RequestMetadata metadata) {
        checkIpLimit(metadata);
        if (rawToken == null || rawToken.isBlank()) {
            throw new InvalidPasswordResetTokenException();
        }
        Instant now = Instant.now();
        String tokenHash = sha256(rawToken.trim());
        PasswordResetToken recoveryToken = tokens.findByTokenHash(tokenHash)
                .filter(token -> token.isUsable(now, PasswordResetToken.PURPOSE_MFA_RECOVERY))
                .orElseThrow(InvalidPasswordResetTokenException::new);

        OperationalUser user = users.findById(recoveryToken.getUserId())
                .orElseThrow(InvalidPasswordResetTokenException::new);
        if (!user.isActive()) {
            throw new AccountInactiveException();
        }
        if (currentPassword == null || !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }

        recoveryToken.markUsed(now);
        tokens.save(recoveryToken);
        mfaService.recoverByEmail(user, metadata);
    }

    private void checkIpLimit(RequestMetadata metadata) {
        if (metadata != null && metadata.ipAddress() != null && !metadata.ipAddress().isBlank()) {
            ipRateLimiter.check(metadata.ipAddress());
        }
    }

    private void issueAndQueuePasswordReset(OperationalUser user, RequestMetadata metadata) {
        Instant now = Instant.now();
        String rawToken = issueToken(user.getId(), PasswordResetToken.PURPOSE_PASSWORD_RESET, now);

        String baseUrl = publicBaseUrl.replaceAll("/+$", "");
        String resetLink = baseUrl + "/redefinir-senha?token=" + rawToken;
        String body = greeting(user.getName()) + "\n\n"
                + "Recebemos uma solicitação para redefinir a senha da sua conta operacional no MarAberto.\n\n"
                + "Acesse o link abaixo (válido por " + resetTokenTtl.toMinutes() + " minutos):\n"
                + resetLink + "\n\n"
                + "Importante: caso você utilize autenticação em dois fatores (MFA), ela continuará ativa após a troca da senha.\n\n"
                + "Se você não solicitou esta alteração, ignore esta mensagem.\n";
        queueEmail("PASSWORD_RESET_EMAIL", user.getEmail(), "MarAberto — Redefinição de senha", body);

        auditTrail.record(AuditEvent.of(
                        user.getId(),
                        AuditActions.PASSWORD_RESET_REQUESTED,
                        "USER",
                        user.getId(),
                        Map.of("role", user.getRole().name()))
                .withIpAddress(metadata == null ? null : metadata.ipAddress()));
    }

    private String issueToken(UUID userId, String purpose, Instant now) {
        tokens.invalidateActiveForUser(userId, purpose, now);
        byte[] rawBytes = new byte[TOKEN_BYTES];
        random.nextBytes(rawBytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(rawBytes);
        Instant expiresAt = now.plus(resetTokenTtl);
        tokens.save(new PasswordResetToken(UUID.randomUUID(), userId, sha256(rawToken), purpose, expiresAt, now));
        return rawToken;
    }

    private void queueEmail(String eventType, String toEmail, String subject, String body) {
        UUID eventId = UUID.randomUUID();
        EmailDispatchMessage message = new EmailDispatchMessage(eventId, toEmail, subject, body);
        try {
            String json = objectMapper.writeValueAsString(message);
            String encrypted = protector.encrypt(json, SensitiveDataProtector.AAD_IDENTITY_OUTBOX);
            jdbc.update(
                    INSERT_OUTBOX_SQL,
                    new MapSqlParameterSource()
                            .addValue("id", eventId)
                            .addValue("eventType", eventType)
                            .addValue("payload", encrypted));
            eventPublisher.publishEvent(new IdentityOutboxEventQueued(eventId));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Falha ao serializar evento de e-mail para outbox", exception);
        }
    }

    private static String greeting(String recipientName) {
        return recipientName != null && !recipientName.isBlank()
                ? "Olá, " + recipientName + ","
                : "Olá,";
    }

    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 indisponível", exception);
        }
    }
}
