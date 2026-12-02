package com.maraberto.identity.api.dto;

import com.maraberto.shared.security.sanitization.Sanitized;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(name = "MfaRecoveryRequest", description = "Solicitação de recuperação de MFA por e-mail usando o challengeToken do login")
public record MfaRecoveryRequest(
        @Schema(description = "Token de desafio MFA obtido após validar a senha", requiredMode = Schema.RequiredMode.REQUIRED)
        @Sanitized
        @NotBlank
        @Size(max = 2048)
        String challengeToken) {
}
