package com.maraberto.identity.api;

import com.maraberto.identity.api.dto.ActiveSessionView;
import com.maraberto.identity.api.dto.AuthResponse;
import com.maraberto.identity.api.dto.AuthenticatedUserResponse;
import com.maraberto.identity.api.dto.ChangePasswordRequest;
import com.maraberto.identity.api.dto.LoginCommand;
import com.maraberto.identity.api.dto.MfaCodeRequest;
import com.maraberto.identity.api.dto.MfaConfirmResponse;
import com.maraberto.identity.api.dto.MfaDisableRequest;
import com.maraberto.identity.api.dto.MfaRecoveryConfirmRequest;
import com.maraberto.identity.api.dto.MfaRecoveryRequest;
import com.maraberto.identity.api.dto.MfaSetupResponse;
import com.maraberto.identity.api.dto.MfaVerifyRequest;
import com.maraberto.identity.api.dto.PasswordResetConfirmRequest;
import com.maraberto.identity.api.dto.PasswordResetRequest;
import com.maraberto.identity.api.dto.PasswordResetStatusResponse;
import com.maraberto.identity.application.AuthenticationService;
import com.maraberto.identity.application.MfaService;
import com.maraberto.identity.application.OriginVerifier;
import com.maraberto.identity.application.PasswordResetService;
import com.maraberto.identity.application.RequestMetadata;
import com.maraberto.identity.application.TrustedDeviceService;
import com.maraberto.identity.infra.security.CookieProperties;
import com.maraberto.identity.infra.security.JwtProperties;
import com.maraberto.shared.api.ApiProblem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Login único e ciclo de vida da sessão dos operadores.
 *
 * <p>O access token volta no corpo (o cliente guarda só em memória); o refresh
 * opaco vai no cookie {@code __Secure-maraberto_rt}. As respostas de erro seguem
 * RFC 9457.
 */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Autenticação", description = "Login único, refresh, logout e operador autenticado")
public class AuthController {

    private final AuthenticationService authenticationService;
    private final MfaService mfaService;
    private final PasswordResetService passwordResetService;
    private final TrustedDeviceService trustedDeviceService;
    private final JwtProperties jwtProperties;
    private final CookieProperties cookieProperties;
    private final OriginVerifier originVerifier;

    public AuthController(
            AuthenticationService authenticationService,
            MfaService mfaService,
            PasswordResetService passwordResetService,
            TrustedDeviceService trustedDeviceService,
            JwtProperties jwtProperties,
            CookieProperties cookieProperties,
            OriginVerifier originVerifier) {
        this.authenticationService = authenticationService;
        this.mfaService = mfaService;
        this.passwordResetService = passwordResetService;
        this.trustedDeviceService = trustedDeviceService;
        this.jwtProperties = jwtProperties;
        this.cookieProperties = cookieProperties;
        this.originVerifier = originVerifier;
    }

    @PostMapping("/login")
    @Operation(summary = "Autenticar operador",
            description = "Aceita e-mail, CPF ou matrícula. Abre a sessão de refresh e devolve o access token.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Sessão emitida",
                    content = @Content(schema = @Schema(implementation = AuthResponse.class))),
            @ApiResponse(responseCode = "400", description = "Requisição inválida (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class))),
            @ApiResponse(responseCode = "401", description = "Credenciais inválidas (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class))),
            @ApiResponse(responseCode = "403", description = "Conta inativa (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public ResponseEntity<AuthResponse> login(
            @Valid @RequestBody LoginCommand command,
            HttpServletRequest request) {
        String trustedDeviceToken = AuthCookie.readTrustedDevice(request, cookieProperties.isSecure());
        AuthenticationService.LoginResult result =
                authenticationService.login(command, trustedDeviceToken, metadata(request));
        if (result.refreshToken() == null) {
            return ResponseEntity.ok(result.response());
        }
        return withRefreshCookie(result, jwtProperties.getRefreshTokenTtl());
    }

    @PostMapping("/mfa/verify")
    @Operation(summary = "Validar segundo fator (TOTP ou código de recuperação)",
            description = "Conclui o login iniciado quando mfaRequired=true.")
    public ResponseEntity<AuthResponse> verifyMfa(
            @Valid @RequestBody MfaVerifyRequest command,
            HttpServletRequest request) {
        AuthenticationService.LoginResult result = authenticationService.verifyMfa(
                command.challengeToken(), command.code(), command.trustDevice(), metadata(request));
        return withRefreshCookie(result, jwtProperties.getRefreshTokenTtl());
    }

    @PostMapping("/mfa/setup")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Iniciar configuração de MFA (TOTP)",
            description = "Gera segredo Base32 e URI otpauth:// para qualquer operador autenticado.")
    public MfaSetupResponse setupMfa(Authentication authentication) {
        return mfaService.setup(UUID.fromString(authentication.getName()));
    }

    @PostMapping("/mfa/confirm")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Confirmar ativação de MFA (TOTP)",
            description = "Valida o primeiro código TOTP e retorna 8 códigos de recuperação de uso único.")
    public MfaConfirmResponse confirmMfa(
            @Valid @RequestBody MfaCodeRequest command,
            Authentication authentication,
            HttpServletRequest request) {
        return mfaService.confirm(
                UUID.fromString(authentication.getName()), command.code(), metadata(request));
    }

    @PostMapping("/mfa/disable")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Desativar MFA (TOTP)",
            description = "Exige senha atual e código TOTP ou código de recuperação; revoga todas as sessões.")
    public ResponseEntity<Void> disableMfa(
            @Valid @RequestBody MfaDisableRequest command,
            Authentication authentication,
            HttpServletRequest request) {
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        String bearer = (authHeader != null && authHeader.startsWith("Bearer "))
                ? authHeader.substring(7).trim()
                : null;
        mfaService.disable(
                UUID.fromString(authentication.getName()),
                command.currentPassword(),
                command.code(),
                metadata(request),
                bearer);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE,
                        AuthCookie.clear(cookieProperties.isSecure()).toString())
                .header(HttpHeaders.SET_COOKIE,
                        AuthCookie.clearTrustedDevice(cookieProperties.isSecure()).toString())
                .build();
    }

    @PostMapping("/mfa/recovery-codes/regenerate")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Regenerar códigos de recuperação de MFA",
            description = "Exige senha atual e código TOTP/recuperação; invalida os códigos anteriores e retorna 8 novos.")
    public MfaConfirmResponse regenerateRecoveryCodes(
            @Valid @RequestBody MfaDisableRequest command,
            Authentication authentication,
            HttpServletRequest request) {
        return mfaService.regenerateRecoveryCodes(
                UUID.fromString(authentication.getName()),
                command.currentPassword(),
                command.code(),
                metadata(request));
    }

    @DeleteMapping("/mfa/trusted-devices")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Revogar dispositivos confiáveis de MFA",
            description = "Exige código MFA novamente no próximo login em todos os dispositivos e limpa o cookie atual.")
    public ResponseEntity<Void> revokeTrustedDevices(
            Authentication authentication,
            HttpServletRequest request) {
        trustedDeviceService.revokeAllForUser(
                UUID.fromString(authentication.getName()), true, metadata(request));
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE,
                        AuthCookie.clearTrustedDevice(cookieProperties.isSecure()).toString())
                .build();
    }

    @GetMapping("/password-reset/status")
    @Operation(summary = "Consultar disponibilidade da recuperação por e-mail")
    public ResponseEntity<PasswordResetStatusResponse> passwordResetStatus() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new PasswordResetStatusResponse(passwordResetService.isEnabled()));
    }

    @PostMapping("/password-reset/request")
    @Operation(summary = "Solicitar redefinição de senha via e-mail",
            description = "Sempre responde 202 Accepted para evitar enumeração de contas.")
    public ResponseEntity<Void> requestPasswordReset(
            @Valid @RequestBody PasswordResetRequest command,
            HttpServletRequest request) {
        passwordResetService.requestReset(command.email(), metadata(request));
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/password-reset/confirm")
    @Operation(summary = "Confirmar nova senha com token recebido por e-mail",
            description = "Redefine a senha e revoga sessões ativas, preservando o MFA caso esteja habilitado.")
    public ResponseEntity<Void> confirmPasswordReset(
            @Valid @RequestBody PasswordResetConfirmRequest command,
            HttpServletRequest request) {
        passwordResetService.confirmReset(command.token(), command.newPassword(), metadata(request));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/mfa/recovery/request")
    @Operation(summary = "Solicitar recuperação de MFA por e-mail",
            description = "Exige challengeToken válido (após senha correta) e envia link de recuperação para o e-mail da conta.")
    public ResponseEntity<Void> requestMfaRecovery(
            @Valid @RequestBody MfaRecoveryRequest command,
            HttpServletRequest request) {
        passwordResetService.requestMfaRecovery(command.challengeToken(), metadata(request));
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/mfa/recovery/confirm")
    @Operation(summary = "Confirmar recuperação de MFA por e-mail",
            description = "Valida o token recebido por e-mail e a senha atual, desativando o MFA e revogando sessões.")
    public ResponseEntity<Void> confirmMfaRecovery(
            @Valid @RequestBody MfaRecoveryConfirmRequest command,
            HttpServletRequest request) {
        passwordResetService.confirmMfaRecovery(
                command.token(), command.currentPassword(), metadata(request));
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE,
                        AuthCookie.clear(cookieProperties.isSecure()).toString())
                .header(HttpHeaders.SET_COOKIE,
                        AuthCookie.clearTrustedDevice(cookieProperties.isSecure()).toString())
                .build();
    }

    @PostMapping("/refresh")
    @Operation(summary = "Renovar a sessão",
            description = "Troca o refresh opaco do cookie por um novo par access + refresh, com rotação.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Sessão renovada",
                    content = @Content(schema = @Schema(implementation = AuthResponse.class))),
            @ApiResponse(responseCode = "401", description = "Sessão inválida ou expirada (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public ResponseEntity<AuthResponse> refresh(
            HttpServletRequest request) {
        originVerifier.verify(request);
        AuthenticationService.LoginResult result = authenticationService.refresh(
                AuthCookie.read(request, cookieProperties.isSecure()), metadata(request));
        return withRefreshCookie(result, jwtProperties.getRefreshTokenTtl());
    }

    @PostMapping("/logout")
    @Operation(summary = "Encerrar a sessão",
            description = "Revoga a família de refresh e apaga o cookie. Idempotente.")
    @ApiResponse(responseCode = "204", description = "Sessão encerrada")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        originVerifier.verify(request);
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        String bearer = (authHeader != null && authHeader.startsWith("Bearer "))
                ? authHeader.substring(7).trim()
                : null;
        authenticationService.logout(AuthCookie.read(request, cookieProperties.isSecure()), bearer);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, AuthCookie.clear(cookieProperties.isSecure()).toString())
                .build();
    }

    @GetMapping("/me")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Operador autenticado",
            description = "Dados públicos do operador dono do access token.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Operador autenticado",
                    content = @Content(schema = @Schema(implementation = AuthenticatedUserResponse.class))),
            @ApiResponse(responseCode = "401", description = "Não autenticado (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public AuthenticatedUserResponse me(Authentication authentication) {
        return authenticationService.currentUser(UUID.fromString(authentication.getName()));
    }

    @GetMapping("/sessions")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Dispositivos conectados",
            description = "Lista as sessões de refresh ativas do operador autenticado, destacando o dispositivo atual.")
    public ResponseEntity<List<ActiveSessionView>> listSessions(
            Authentication authentication,
            HttpServletRequest request) {
        List<ActiveSessionView> sessions = authenticationService.activeSessions(
                UUID.fromString(authentication.getName()),
                AuthCookie.read(request, cookieProperties.isSecure()));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(sessions);
    }

    @DeleteMapping("/sessions/others")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Desconectar outros dispositivos",
            description = "Revoga todas as sessões de refresh do operador exceto o dispositivo atual.")
    public ResponseEntity<Void> revokeOtherSessions(
            Authentication authentication,
            HttpServletRequest request) {
        authenticationService.revokeOtherSessions(
                UUID.fromString(authentication.getName()),
                AuthCookie.read(request, cookieProperties.isSecure()));
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/sessions/{sessionId}")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Desconectar um dispositivo",
            description = "Revoga a família de refresh informada se pertencer ao operador autenticado.")
    public ResponseEntity<Void> revokeSession(
            @PathVariable UUID sessionId,
            Authentication authentication,
            HttpServletRequest request) {
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        String bearer = (authHeader != null && authHeader.startsWith("Bearer "))
                ? authHeader.substring(7).trim()
                : null;
        boolean revokedCurrent = authenticationService.revokeSession(
                UUID.fromString(authentication.getName()),
                sessionId,
                AuthCookie.read(request, cookieProperties.isSecure()),
                bearer);
        if (revokedCurrent) {
            return ResponseEntity.noContent()
                    .header(HttpHeaders.SET_COOKIE,
                            AuthCookie.clear(cookieProperties.isSecure()).toString())
                    .build();
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/password")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Trocar a senha",
            description = "Valida a senha atual, aplica a política e revoga todas as sessões. "
                    + "Define a senha definitiva quando a temporária está pendente.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Senha alterada; entre novamente"),
            @ApiResponse(responseCode = "400", description = "Senha nova não atende à política (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class))),
            @ApiResponse(responseCode = "401", description = "Senha atual incorreta (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class))),
            @ApiResponse(responseCode = "403", description = "Senha temporária expirada (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public ResponseEntity<Void> changePassword(
            @Valid @RequestBody ChangePasswordRequest command,
            Authentication authentication,
            HttpServletRequest request) {
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        String bearer = (authHeader != null && authHeader.startsWith("Bearer "))
                ? authHeader.substring(7).trim()
                : null;
        authenticationService.changePassword(
                UUID.fromString(authentication.getName()),
                command.currentPassword(),
                command.newPassword(),
                metadata(request),
                bearer);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE,
                        AuthCookie.clear(cookieProperties.isSecure()).toString())
                .build();
    }

    private ResponseEntity<AuthResponse> withRefreshCookie(
            AuthenticationService.LoginResult result,
            Duration maxAge) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(HttpStatus.OK)
                .header(HttpHeaders.SET_COOKIE,
                        AuthCookie.create(result.refreshToken(), maxAge, cookieProperties.isSecure())
                                .toString());
        if (result.trustedDeviceToken() != null) {
            builder.header(HttpHeaders.SET_COOKIE,
                    AuthCookie.createTrustedDevice(
                                    result.trustedDeviceToken(),
                                    trustedDeviceService.getTtl(),
                                    cookieProperties.isSecure())
                            .toString());
        }
        return builder.body(result.response());
    }

    private RequestMetadata metadata(HttpServletRequest request) {
        // O container resolve X-Forwarded-For apenas de proxy confiável
        // (`server.forward-headers-strategy=native`); ler o cabeçalho à mão
        // permitiria que qualquer cliente forjasse o próprio IP.
        return new RequestMetadata(request.getHeader(HttpHeaders.USER_AGENT), request.getRemoteAddr());
    }
}
