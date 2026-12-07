package com.maraberto.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.maraberto.audit.api.AuditTrail;
import com.maraberto.identity.application.MfaService;
import com.maraberto.identity.application.RefreshTokenService;
import com.maraberto.identity.application.TrustedDeviceService;
import com.maraberto.identity.domain.MfaAlreadyEnabledException;
import com.maraberto.identity.domain.OperationalUser;
import com.maraberto.identity.domain.Role;
import com.maraberto.identity.infra.OperationalUserRepository;
import com.maraberto.identity.infra.UserRecoveryCodeRepository;
import com.maraberto.identity.infra.security.JwtService;
import com.maraberto.identity.infra.security.TokenRevocationService;
import com.maraberto.identity.infra.security.TotpGenerator;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class MfaServiceSecurityTests {

    @Test
    void setupRejectsUserWhoAlreadyHasMfaEnabledWithoutDisablingIt() {
        OperationalUserRepository users = mock(OperationalUserRepository.class);
        MfaService service = new MfaService(
                users,
                mock(UserRecoveryCodeRepository.class),
                new TotpGenerator(),
                mock(PasswordEncoder.class),
                mock(RefreshTokenService.class),
                mock(TokenRevocationService.class),
                mock(JwtService.class),
                mock(TrustedDeviceService.class),
                mock(AuditTrail.class));

        UUID userId = UUID.randomUUID();
        OperationalUser user = new OperationalUser(
                userId,
                "Operador",
                "GV-101",
                "op@maraberto.dev",
                "email-bidx",
                "52998224725",
                "cpf-bidx",
                "hash",
                Role.LIFEGUARD);
        user.stageTotpSecret("JBSWY3DPEHPK3PXP", Instant.now());
        user.enableTotp(Instant.now());
        when(users.findById(userId)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.setup(userId))
                .isInstanceOf(MfaAlreadyEnabledException.class);

        assertThat(user.isTotpEnabled()).isTrue();
        assertThat(user.getTotpSecret()).isEqualTo("JBSWY3DPEHPK3PXP");
        verify(users, never()).save(any());
    }
}
