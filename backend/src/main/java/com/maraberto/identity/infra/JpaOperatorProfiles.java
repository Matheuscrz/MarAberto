package com.maraberto.identity.infra;

import com.maraberto.identity.api.OperatorProfile;
import com.maraberto.identity.api.OperatorProfiles;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Perfis a partir de projeção JPQL enxuta: seleciona apenas {@code id},
 * {@code name} e {@code badgeNumber}, decifrando somente o nome sem carregar
 * nem decifrar CPF, e-mail, hash de senha ou segredo TOTP.
 */
@Component
public class JpaOperatorProfiles implements OperatorProfiles {

    private final OperationalUserRepository users;

    public JpaOperatorProfiles(OperationalUserRepository users) {
        this.users = users;
    }

    @Override
    public Optional<OperatorProfile> find(UUID userId) {
        return users.findOperatorProfileById(userId);
    }

    @Override
    public List<OperatorProfile> findAll(Collection<UUID> userIds) {
        if (userIds.isEmpty()) {
            return List.of();
        }
        return users.findOperatorProfilesByIds(userIds);
    }
}
