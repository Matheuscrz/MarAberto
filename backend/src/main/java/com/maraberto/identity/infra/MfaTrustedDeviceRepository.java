package com.maraberto.identity.infra;

import com.maraberto.identity.domain.MfaTrustedDevice;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MfaTrustedDeviceRepository extends JpaRepository<MfaTrustedDevice, UUID> {

    Optional<MfaTrustedDevice> findByTokenHash(String tokenHash);

    @Modifying
    @Query("UPDATE MfaTrustedDevice d SET d.revokedAt = :now WHERE d.userId = :userId AND d.revokedAt IS NULL")
    int revokeAllForUser(@Param("userId") UUID userId, @Param("now") Instant now);
}
