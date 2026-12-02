package com.maraberto.identity.infra;

import com.maraberto.identity.application.MfaService;
import com.maraberto.identity.domain.OperationalUser;
import com.maraberto.identity.domain.Role;
import com.maraberto.shared.security.crypto.BlindIndexer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recuperação de emergência de MFA para administrador (`ADMIN`) via variável
 * de ambiente no boot (`ADMIN_MFA_RECOVERY_EMAIL`).
 *
 * <p>Permite destravar o acesso caso o único administrador perca o aparelho
 * autenticador e os códigos de recuperação, exigindo acesso ao servidor/infra.
 */
@Component
public class AdminMfaRecoveryRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminMfaRecoveryRunner.class);

    private final OperationalUserRepository users;
    private final BlindIndexer blindIndexer;
    private final MfaService mfaService;
    private final String recoveryEmail;

    public AdminMfaRecoveryRunner(
            OperationalUserRepository users,
            BlindIndexer blindIndexer,
            MfaService mfaService,
            @Value("${maraberto.identity.mfa-recovery-email:}") String recoveryEmail) {
        this.users = users;
        this.blindIndexer = blindIndexer;
        this.mfaService = mfaService;
        this.recoveryEmail = recoveryEmail;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (recoveryEmail == null || recoveryEmail.isBlank()) {
            return;
        }
        String emailBidx = blindIndexer.index(recoveryEmail.trim());
        users.findByEmailBidx(emailBidx)
                .filter(OperationalUser::isActive)
                .filter(user -> user.getRole() == Role.ADMIN)
                .filter(OperationalUser::isTotpEnabled)
                .ifPresent(admin -> {
                    mfaService.adminReset(admin, admin.getId(), null);
                    log.warn("MFA do administrador recuperado via ADMIN_MFA_RECOVERY_EMAIL no boot. "
                            + "Remova a variável após entrar no sistema.");
                });
    }
}
