package com.maraberto.operations.infra;

import com.maraberto.operations.domain.ShiftSession;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ShiftSessionRepository extends JpaRepository<ShiftSession, UUID> {

    Optional<ShiftSession> findByUserIdAndEndedAtIsNull(UUID userId);

    /**
     * Plantão aberto cujo último sinal de vida está dentro do lease.
     *
     * <p>A condição fica na consulta (e não em código depois da leitura) para
     * que a expiração preguiçosa valha também no {@code move}/{@code heartbeat}
     * sem precisar marcar a linha: um plantão vencido simplesmente não existe
     * mais para o console.
     */
    Optional<ShiftSession> findByUserIdAndEndedAtIsNullAndLastSeenAtGreaterThanEqual(
            UUID userId, Instant aliveSince);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE ShiftSession s
               SET s.lastSeenAt = :now,
                   s.updatedAt = :now
             WHERE s.userId = :userId
               AND s.endedAt IS NULL
               AND s.lastSeenAt >= :aliveSince
            """)
    int touchActiveShift(
            @Param("userId") UUID userId,
            @Param("now") Instant now,
            @Param("aliveSince") Instant aliveSince);

    boolean existsByUserIdAndEndedAtIsNull(UUID userId);
}
