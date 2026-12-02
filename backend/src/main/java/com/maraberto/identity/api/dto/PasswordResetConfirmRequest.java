package com.maraberto.identity.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(name = "PasswordResetConfirmRequest", description = "Confirmação da nova senha via token de e-mail")
public record PasswordResetConfirmRequest(
        @Schema(description = "Token recebido por e-mail", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        @Size(max = 256)
        String token,
        @Schema(description = "Nova senha definitiva", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        @Size(min = 12, max = 128)
        String newPassword) {
}
