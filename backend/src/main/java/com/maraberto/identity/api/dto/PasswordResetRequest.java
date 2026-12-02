package com.maraberto.identity.api.dto;

import com.maraberto.shared.security.sanitization.Sanitized;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(name = "PasswordResetRequest", description = "Solicitação de redefinição de senha via e-mail")
public record PasswordResetRequest(
        @Schema(description = "E-mail corporativo cadastrado", requiredMode = Schema.RequiredMode.REQUIRED)
        @Sanitized
        @NotBlank
        @Email
        @Size(max = 254)
        String email) {
}
