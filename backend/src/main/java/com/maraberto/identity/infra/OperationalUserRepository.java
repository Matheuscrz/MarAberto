package com.maraberto.identity.infra;

import com.maraberto.identity.api.OperatorProfile;
import com.maraberto.identity.api.dto.AuthenticatedUserResponse;
import com.maraberto.identity.domain.OperationalUser;
import com.maraberto.identity.domain.Role;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OperationalUserRepository
        extends JpaRepository<OperationalUser, UUID>, JpaSpecificationExecutor<OperationalUser> {

    Optional<OperationalUser> findByEmailBidx(String emailBidx);

    Optional<OperationalUser> findByCpfBidx(String cpfBidx);

    Optional<OperationalUser> findByBadgeNumber(String badgeNumber);

    boolean existsByCpfBidx(String cpfBidx);

    boolean existsByEmailBidx(String emailBidx);

    boolean existsByBadgeNumber(String badgeNumber);

    boolean existsByRoleAndActiveTrue(Role role);

    @Query("SELECT u.role FROM OperationalUser u WHERE u.id = :id AND u.active = true")
    Optional<Role> findActiveRoleById(@Param("id") UUID id);

    @Query("SELECT u.id FROM OperationalUser u WHERE u.role = :role AND u.active = true")
    List<UUID> findActiveIdsByRole(@Param("role") Role role);

    @Query("""
            SELECT new com.maraberto.identity.api.OperatorProfile(u.id, u.name, u.badgeNumber)
              FROM OperationalUser u
             WHERE u.id = :id
            """)
    Optional<OperatorProfile> findOperatorProfileById(@Param("id") UUID id);

    @Query("""
            SELECT new com.maraberto.identity.api.OperatorProfile(u.id, u.name, u.badgeNumber)
              FROM OperationalUser u
             WHERE u.id IN :ids
            """)
    List<OperatorProfile> findOperatorProfilesByIds(@Param("ids") Collection<UUID> ids);

    @Query("""
            SELECT new com.maraberto.identity.api.dto.AuthenticatedUserResponse(
                   u.id, u.name, u.role, u.badgeNumber, u.mustChangePassword, u.email, u.totpEnabled)
              FROM OperationalUser u
             WHERE u.id = :id AND u.active = true
            """)
    Optional<AuthenticatedUserResponse> findAuthenticatedUserById(@Param("id") UUID id);

    /**
     * Projeção enxuta para a listagem administrativa: evita ler e decifrar
     * CPF, segredo TOTP e hash de senha que não entram na resposta.
     */
    interface AdminUserSummary {
        UUID getId();

        String getName();

        String getEmail();

        String getBadgeNumber();

        Role getRole();

        boolean isActive();

        boolean isMustChangePassword();

        boolean isTotpEnabled();

        Instant getTemporaryPasswordExpiresAt();

        Instant getPasswordChangedAt();

        Instant getCreatedAt();

        Long getSeq();
    }
}
