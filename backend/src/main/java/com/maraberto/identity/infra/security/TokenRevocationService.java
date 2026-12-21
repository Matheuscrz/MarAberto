package com.maraberto.identity.infra.security;

import com.maraberto.shared.redis.RedisAvailabilityGuard;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Revogação imediata de access tokens JWT (blacklist por {@code jti} e corte
 * por usuário {@code tokensValidAfter}).
 *
 * <p>Usa Redis quando disponível (compartilhado entre réplicas) e recorre ao
 * fallback opcional em PostgreSQL (além do cache local em memória) quando o
 * Redis estiver indisponível, garantindo revogação consistente entre réplicas.
 */
@Service
public class TokenRevocationService {

    private static final Logger log = LoggerFactory.getLogger(TokenRevocationService.class);
    private static final String JTI_PREFIX = "maraberto:jwt:revoked:jti:";
    private static final String USER_PREFIX = "maraberto:jwt:revoked:user:";

    private final ObjectProvider<StringRedisTemplate> redisProvider;
    private final ObjectProvider<JdbcTemplate> jdbcProvider;
    private final Duration accessTokenTtl;
    private final RedisAvailabilityGuard redisGuard;
    private final boolean dbFallbackEnabled;
    private final ConcurrentMap<String, Instant> localRevokedJtis = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, Instant> localUserCutoff = new ConcurrentHashMap<>();
    private volatile Instant dbFallbackActiveUntil = Instant.EPOCH;

    @Autowired
    public TokenRevocationService(
            ObjectProvider<StringRedisTemplate> redisProvider,
            ObjectProvider<JdbcTemplate> jdbcProvider,
            JwtProperties jwtProperties,
            RedisAvailabilityGuard redisGuard,
            @Value("${maraberto.security.jwt.db-fallback-enabled:true}") boolean dbFallbackEnabled) {
        this.redisProvider = redisProvider;
        this.jdbcProvider = jdbcProvider;
        this.accessTokenTtl = jwtProperties.getAccessTokenTtl();
        this.redisGuard = redisGuard;
        this.dbFallbackEnabled = dbFallbackEnabled;
    }

    public TokenRevocationService(
            ObjectProvider<StringRedisTemplate> redisProvider,
            JwtProperties jwtProperties,
            RedisAvailabilityGuard redisGuard) {
        this(redisProvider, null, jwtProperties, redisGuard, true);
    }

    public TokenRevocationService(
            ObjectProvider<StringRedisTemplate> redisProvider,
            JwtProperties jwtProperties) {
        this(redisProvider, null, jwtProperties, new RedisAvailabilityGuard(Duration.ofSeconds(15)), true);
    }

    /** Revoga um único access token (ex.: logout). */
    public void revokeToken(String jti, Instant expiresAt) {
        if (jti == null || jti.isBlank()) {
            return;
        }
        Instant now = Instant.now();
        Instant effectiveExpiry = (expiresAt != null && expiresAt.isAfter(now))
                ? expiresAt
                : now.plus(accessTokenTtl);
        Duration ttl = Duration.between(now, effectiveExpiry);
        if (ttl.isNegative() || ttl.isZero()) {
            return;
        }

        localRevokedJtis.put(jti, effectiveExpiry);
        pruneLocalJtis(now);

        if (tryWriteRedisJti(jti, ttl)) {
            return;
        }
        markDbFallbackActive(now);
        persistRevokedJtiInDb(jti, effectiveExpiry, now);
    }

    /**
     * Invalida todos os access tokens emitidos antes de {@code revokedAt} para
     * o usuário (ex.: desativação, mudança de papel, reset/troca de senha).
     */
    public void revokeAllForUser(UUID userId, Instant revokedAt) {
        if (userId == null) {
            return;
        }
        // JWT `iat` (RFC 7519) tem granularidade de segundos: truncar evita
        // rejeitar um novo login emitido no mesmo segundo logo após a troca de senha.
        Instant now = Instant.now();
        Instant cutoff = (revokedAt != null ? revokedAt : now).truncatedTo(ChronoUnit.SECONDS);
        localUserCutoff.put(userId, cutoff);

        Duration ttl = accessTokenTtl.plusSeconds(30);
        if (tryWriteRedisUserCutoff(userId, cutoff, ttl)) {
            return;
        }
        markDbFallbackActive(now);
        persistUserCutoffInDb(userId, cutoff, now.plus(ttl), now);
    }

    /** Verifica se o token foi revogado por {@code jti} ou por corte do usuário. */
    public boolean isRevoked(String jti, UUID userId, Instant issuedAt) {
        Instant now = Instant.now();
        if (jti != null && !jti.isBlank()) {
            Instant localExp = localRevokedJtis.get(jti);
            if (localExp != null) {
                if (localExp.isAfter(now)) {
                    return true;
                }
                localRevokedJtis.remove(jti, localExp);
            }
        }
        if (userId != null && issuedAt != null) {
            Instant cutoff = localUserCutoff.get(userId);
            if (cutoff != null && issuedAt.isBefore(cutoff)) {
                return true;
            }
        }

        Boolean redisResult = tryReadRedisRevocation(jti, userId, issuedAt);
        if (Boolean.TRUE.equals(redisResult)) {
            return true;
        }
        if (redisResult == null) {
            markDbFallbackActive(now);
            return isRevokedInDb(jti, userId, issuedAt, now);
        }
        if (now.isBefore(dbFallbackActiveUntil)) {
            return isRevokedInDb(jti, userId, issuedAt, now);
        }
        return false;
    }

    private boolean tryWriteRedisJti(String jti, Duration ttl) {
        StringRedisTemplate redis = redisProvider != null ? redisProvider.getIfAvailable() : null;
        if (redis == null || !redisGuard.allowAttempt()) {
            return false;
        }
        try {
            redis.opsForValue().set(JTI_PREFIX + jti, "1", ttl);
            redisGuard.recordSuccess();
            return true;
        } catch (RuntimeException exception) {
            redisGuard.recordFailure(exception);
            log.debug("Redis indisponível ao registrar blacklist de jti; usando fallback", exception);
            return false;
        }
    }

    private boolean tryWriteRedisUserCutoff(UUID userId, Instant cutoff, Duration ttl) {
        StringRedisTemplate redis = redisProvider != null ? redisProvider.getIfAvailable() : null;
        if (redis == null || !redisGuard.allowAttempt()) {
            return false;
        }
        try {
            redis.opsForValue().set(USER_PREFIX + userId, Long.toString(cutoff.toEpochMilli()), ttl);
            redisGuard.recordSuccess();
            return true;
        } catch (RuntimeException exception) {
            redisGuard.recordFailure(exception);
            log.debug("Redis indisponível ao registrar revogação por usuário; usando fallback", exception);
            return false;
        }
    }

    private Boolean tryReadRedisRevocation(String jti, UUID userId, Instant issuedAt) {
        StringRedisTemplate redis = redisProvider != null ? redisProvider.getIfAvailable() : null;
        if (redis == null || !redisGuard.allowAttempt()) {
            return null;
        }
        try {
            boolean hasJti = jti != null && !jti.isBlank();
            boolean hasUser = userId != null && issuedAt != null;
            if (hasJti && hasUser) {
                var values = redis.opsForValue().multiGet(java.util.List.of(
                        JTI_PREFIX + jti, USER_PREFIX + userId));
                redisGuard.recordSuccess();
                if (values != null && values.size() == 2) {
                    if (values.get(0) != null) {
                        return true;
                    }
                    String rawCutoff = values.get(1);
                    if (rawCutoff != null && issuedAt.toEpochMilli() < Long.parseLong(rawCutoff)) {
                        return true;
                    }
                }
                return false;
            }
            if (hasJti) {
                boolean revoked = Boolean.TRUE.equals(redis.hasKey(JTI_PREFIX + jti));
                redisGuard.recordSuccess();
                return revoked;
            }
            if (hasUser) {
                String rawCutoff = redis.opsForValue().get(USER_PREFIX + userId);
                redisGuard.recordSuccess();
                return rawCutoff != null && issuedAt.toEpochMilli() < Long.parseLong(rawCutoff);
            }
            return false;
        } catch (RuntimeException exception) {
            redisGuard.recordFailure(exception);
            log.debug("Redis indisponível ao consultar blacklist JWT; consultando fallback", exception);
            return null;
        }
    }

    private void persistRevokedJtiInDb(String jti, Instant expiresAt, Instant now) {
        JdbcTemplate jdbc = activeJdbcFallback();
        if (jdbc == null) {
            return;
        }
        try {
            jdbc.update(
                    """
                    INSERT INTO identity_revoked_tokens (jti, expires_at)
                    VALUES (?, ?)
                    ON CONFLICT (jti) DO UPDATE SET expires_at = EXCLUDED.expires_at
                    """,
                    jti,
                    Timestamp.from(expiresAt));
            jdbc.update("DELETE FROM identity_revoked_tokens WHERE expires_at <= ?", Timestamp.from(now));
        } catch (RuntimeException exception) {
            log.debug("Falha ao persistir jti revogado no fallback PostgreSQL", exception);
        }
    }

    private void persistUserCutoffInDb(UUID userId, Instant cutoff, Instant expiresAt, Instant now) {
        JdbcTemplate jdbc = activeJdbcFallback();
        if (jdbc == null) {
            return;
        }
        try {
            jdbc.update(
                    """
                    INSERT INTO identity_user_token_cutoffs (user_id, revoked_before, expires_at)
                    VALUES (?, ?, ?)
                    ON CONFLICT (user_id) DO UPDATE SET
                        revoked_before = GREATEST(identity_user_token_cutoffs.revoked_before, EXCLUDED.revoked_before),
                        expires_at = EXCLUDED.expires_at
                    """,
                    userId,
                    Timestamp.from(cutoff),
                    Timestamp.from(expiresAt));
            jdbc.update("DELETE FROM identity_user_token_cutoffs WHERE expires_at <= ?", Timestamp.from(now));
        } catch (RuntimeException exception) {
            log.debug("Falha ao persistir corte de usuário no fallback PostgreSQL", exception);
        }
    }

    private boolean isRevokedInDb(String jti, UUID userId, Instant issuedAt, Instant now) {
        JdbcTemplate jdbc = activeJdbcFallback();
        if (jdbc == null) {
            return false;
        }
        try {
            Timestamp nowTs = Timestamp.from(now);
            if (jti != null && !jti.isBlank()) {
                Integer hit = jdbc.query(
                        "SELECT 1 FROM identity_revoked_tokens WHERE jti = ? AND expires_at > ? LIMIT 1",
                        rs -> rs.next() ? 1 : null,
                        jti,
                        nowTs);
                if (hit != null) {
                    return true;
                }
            }
            if (userId != null && issuedAt != null) {
                Instant dbCutoff = jdbc.query(
                        "SELECT revoked_before FROM identity_user_token_cutoffs WHERE user_id = ? AND expires_at > ?",
                        rs -> rs.next() ? rs.getTimestamp(1).toInstant() : null,
                        userId,
                        nowTs);
                if (dbCutoff != null && issuedAt.isBefore(dbCutoff)) {
                    return true;
                }
            }
        } catch (RuntimeException exception) {
            log.debug("Falha ao consultar blacklist JWT no fallback PostgreSQL", exception);
        }
        return false;
    }

    private JdbcTemplate activeJdbcFallback() {
        if (!dbFallbackEnabled || jdbcProvider == null) {
            return null;
        }
        return jdbcProvider.getIfAvailable();
    }

    private void markDbFallbackActive(Instant now) {
        Instant target = now.plus(accessTokenTtl).plusSeconds(60);
        Instant current = dbFallbackActiveUntil;
        if (target.isAfter(current)) {
            dbFallbackActiveUntil = target;
        }
    }

    private void pruneLocalJtis(Instant now) {
        if (localRevokedJtis.size() > 1000) {
            localRevokedJtis.entrySet().removeIf(entry -> !entry.getValue().isAfter(now));
        }
    }
}
