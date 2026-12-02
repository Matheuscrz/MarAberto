package com.maraberto.identity.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(name = "MfaRecoveryConfirmRequest", description = "Confirmação da recuperação de MFA por e-mail mediante senha atual")
public record MfaRecoveryConfirmRequest(
        @Schema(description = "Token recebido por e-mail", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        @Size(max = 256)
        String token,
        @Schema(description = "Senha atual da conta para dupla confirmação", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        @Size(max = 128)
        String currentPassword) {
}
