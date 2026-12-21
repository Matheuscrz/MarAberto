package com.maraberto.identity.application;

import com.maraberto.audit.api.AuditActions;
import com.maraberto.audit.api.AuditEvent;
import com.maraberto.audit.api.AuditTrail;
import com.maraberto.identity.api.dto.MfaConfirmResponse;
import com.maraberto.identity.api.dto.MfaSetupResponse;
import com.maraberto.identity.domain.InvalidCredentialsException;
import com.maraberto.identity.domain.InvalidRefreshTokenException;
import com.maraberto.identity.domain.MfaAlreadyEnabledException;
import com.maraberto.identity.domain.OperationalUser;
import com.maraberto.identity.domain.UserRecoveryCode;
import com.maraberto.identity.infra.OperationalUserRepository;
import com.maraberto.identity.infra.UserRecoveryCodeRepository;
import com.maraberto.identity.infra.security.JwtService;
import com.maraberto.identity.infra.security.TokenRevocationService;
import com.maraberto.identity.infra.security.TotpGenerator;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gestão opcional de segundo fator (TOTP RFC 6238) e códigos de recuperação de
 * uso único para operadores autenticados ({@code LIFEGUARD},
 * {@code COORDINATOR} e {@code ADMIN}).
 */
@Service
public class MfaService {

    private static final String ISSUER = "MarAberto";
    private static final int RECOVERY_CODE_COUNT = 8;
    private static final String RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final OperationalUserRepository users;
    private final UserRecoveryCodeRepository recoveryCodes;
    private final TotpGenerator totpGenerator;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;
    private final TokenRevocationService tokenRevocationService;
    private final JwtService jwtService;
    private final TrustedDeviceService trustedDeviceService;
    private final AuditTrail auditTrail;
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentMap<UUID, Long> lastUsedTotpStep = new ConcurrentHashMap<>();

    public MfaService(
            OperationalUserRepository users,
            UserRecoveryCodeRepository recoveryCodes,
            TotpGenerator totpGenerator,
            PasswordEncoder passwordEncoder,
            RefreshTokenService refreshTokenService,
            TokenRevocationService tokenRevocationService,
            JwtService jwtService,
            TrustedDeviceService trustedDeviceService,
            AuditTrail auditTrail) {
        this.users = users;
        this.recoveryCodes = recoveryCodes;
        this.totpGenerator = totpGenerator;
        this.passwordEncoder = passwordEncoder;
        this.refreshTokenService = refreshTokenService;
        this.tokenRevocationService = tokenRevocationService;
        this.jwtService = jwtService;
        this.trustedDeviceService = trustedDeviceService;
        this.auditTrail = auditTrail;
    }

    @Transactional
    public MfaSetupResponse setup(UUID userId) {
        OperationalUser user = requireActiveUser(userId);
        if (user.isTotpEnabled()) {
            throw new MfaAlreadyEnabledException();
        }
        String secret = totpGenerator.generateSecret();
        user.stageTotpSecret(secret, Instant.now());
        users.save(user);
        String accountLabel = user.getEmail();
        String uri = totpGenerator.buildOtpAuthUri(ISSUER, accountLabel, secret);
        return new MfaSetupResponse(secret, uri);
    }

    @Transactional
    public MfaConfirmResponse confirm(UUID userId, String code, RequestMetadata metadata) {
        OperationalUser user = requireActiveUser(userId);
        Instant now = Instant.now();
        if (user.getTotpSecret() == null || !totpGenerator.verifyCode(user.getTotpSecret(), code, now)) {
            throw new InvalidCredentialsException();
        }
        user.enableTotp(now);
        users.save(user);

        List<String> plainCodes = replaceRecoveryCodes(userId, now);

        auditTrail.record(AuditEvent.of(
                        userId, AuditActions.MFA_ENABLED, "USER", userId, Map.of("role", user.getRole().name()))
                .withIpAddress(metadata == null ? null : metadata.ipAddress()));

        return new MfaConfirmResponse(plainCodes);
    }

    /**
     * Gera um novo conjunto de 8 códigos de recuperação, invalidando os anteriores.
     * Exige senha atual e código TOTP ou de recuperação válido.
     */
    @Transactional
    public MfaConfirmResponse regenerateRecoveryCodes(
            UUID userId, String currentPassword, String code, RequestMetadata metadata) {
        OperationalUser user = requireActiveUser(userId);
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
        if (!verifyChallengeCode(user, code)) {
            throw new InvalidCredentialsException();
        }
        Instant now = Instant.now();
        List<String> plainCodes = replaceRecoveryCodes(userId, now);

        auditTrail.record(AuditEvent.of(
                        userId,
                        AuditActions.MFA_RECOVERY_REGENERATED,
                        "USER",
                        userId,
                        Map.of("role", user.getRole().name()))
                .withIpAddress(metadata == null ? null : metadata.ipAddress()));

        return new MfaConfirmResponse(plainCodes);
    }

    /**
     * Desativa o MFA por ação administrativa da TI (ex.: perda de dispositivo e códigos)
     * e revoga todas as sessões ativas do usuário alvo.
     */
    @Transactional
    public void adminReset(OperationalUser user, UUID actorId, RequestMetadata metadata) {
        clearMfaAndSessions(user, metadata);
        auditTrail.record(AuditEvent.of(
                        actorId,
                        AuditActions.MFA_ADMIN_RESET,
                        "USER",
                        user.getId(),
                        Map.of("role", user.getRole().name()))
                .withIpAddress(metadata == null ? null : metadata.ipAddress()));
    }

    /**
     * Desativa o MFA após confirmação dupla (link por e-mail + senha atual).
     */
    @Transactional
    public void recoverByEmail(OperationalUser user, RequestMetadata metadata) {
        clearMfaAndSessions(user, metadata);
        auditTrail.record(AuditEvent.of(
                        user.getId(),
                        AuditActions.MFA_EMAIL_RECOVERED,
                        "USER",
                        user.getId(),
                        Map.of("role", user.getRole().name()))
                .withIpAddress(metadata == null ? null : metadata.ipAddress()));
    }

    private void clearMfaAndSessions(OperationalUser user, RequestMetadata metadata) {
        Instant now = Instant.now();
        user.disableTotp(now);
        users.save(user);
        recoveryCodes.deleteByUserId(user.getId());
        trustedDeviceService.revokeAllForUser(user.getId(), false, metadata);
        refreshTokenService.revokeAllForUser(user.getId());
        tokenRevocationService.revokeAllForUser(user.getId(), now);
    }

    @Transactional
    public void disable(UUID userId, String currentPassword, String code, RequestMetadata metadata) {
        disable(userId, currentPassword, code, metadata, null);
    }

    @Transactional
    public void disable(
            UUID userId,
            String currentPassword,
            String code,
            RequestMetadata metadata,
            String currentBearerToken) {
        OperationalUser user = requireActiveUser(userId);
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
        if (!verifyChallengeCode(user, code)) {
            throw new InvalidCredentialsException();
        }
        Instant now = Instant.now();
        user.disableTotp(now);
        users.save(user);
        recoveryCodes.deleteByUserId(userId);
        trustedDeviceService.revokeAllForUser(userId, false, metadata);
        refreshTokenService.revokeAllForUser(userId);
        tokenRevocationService.revokeAllForUser(userId, now);
        revokeBearerIfPresent(currentBearerToken);

        auditTrail.record(AuditEvent.of(
                        userId, AuditActions.MFA_DISABLED, "USER", userId, Map.of("role", user.getRole().name()))
                .withIpAddress(metadata == null ? null : metadata.ipAddress()));
    }

    private void revokeBearerIfPresent(String bearerToken) {
        if (bearerToken == null || bearerToken.isBlank()) {
            return;
        }
        try {
            Claims claims = jwtService.validateAndExtractClaims(bearerToken.trim());
            Date exp = claims.getExpiration();
            tokenRevocationService.revokeToken(
                    claims.getId(), exp == null ? null : exp.toInstant());
        } catch (JwtException | IllegalArgumentException ignored) {
            // Token já expirado ou inválido não precisa entrar na blacklist.
        }
    }

    /**
     * Valida o código TOTP atual ou consome um código de recuperação de uso único.
     */
    @Transactional
    public boolean verifyChallengeCode(OperationalUser user, String rawCode) {
        if (!user.isTotpEnabled() || rawCode == null || rawCode.isBlank()) {
            return false;
        }
        Instant now = Instant.now();
        OptionalLong matchedStep = totpGenerator.findMatchingStep(user.getTotpSecret(), rawCode, now);
        if (matchedStep.isPresent()) {
            long step = matchedStep.getAsLong();
            AtomicBoolean accepted = new AtomicBoolean(false);
            lastUsedTotpStep.compute(user.getId(), (ignored, previous) -> {
                if (previous != null && step <= previous) {
                    return previous;
                }
                accepted.set(true);
                return step;
            });
            if (lastUsedTotpStep.size() > 5000) {
                long staleCutoff = (now.getEpochSecond() / 30L) - 10L;
                lastUsedTotpStep.entrySet().removeIf(entry -> entry.getValue() < staleCutoff);
            }
            return accepted.get();
        }
        String hash = hashRecoveryCode(rawCode);
        return recoveryCodes.findByUserIdAndCodeHashAndUsedAtIsNull(user.getId(), hash)
                .map(code -> {
                    code.markUsed(now);
                    recoveryCodes.save(code);
                    return true;
                })
                .orElse(false);
    }

    private OperationalUser requireActiveUser(UUID userId) {
        return users.findById(userId)
                .filter(OperationalUser::isActive)
                .orElseThrow(InvalidRefreshTokenException::new);
    }

    private List<String> replaceRecoveryCodes(UUID userId, Instant now) {
        recoveryCodes.deleteByUserId(userId);
        List<String> plainCodes = generateRecoveryCodes();
        List<UserRecoveryCode> entities = new ArrayList<>(plainCodes.size());
        for (String plain : plainCodes) {
            entities.add(new UserRecoveryCode(UUID.randomUUID(), userId, hashRecoveryCode(plain), now));
        }
        recoveryCodes.saveAll(entities);
        return plainCodes;
    }

    private List<String> generateRecoveryCodes() {
        List<String> codes = new ArrayList<>(RECOVERY_CODE_COUNT);
        for (int i = 0; i < RECOVERY_CODE_COUNT; i++) {
            StringBuilder sb = new StringBuilder(9);
            for (int j = 0; j < 8; j++) {
                if (j == 4) {
                    sb.append('-');
                }
                sb.append(RECOVERY_ALPHABET.charAt(random.nextInt(RECOVERY_ALPHABET.length())));
            }
            codes.add(sb.toString());
        }
        return codes;
    }

    static String hashRecoveryCode(String rawCode) {
        String normalized = rawCode.trim().replace("-", "").replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 indisponível", exception);
        }
    }
}
