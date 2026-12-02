package com.maraberto.identity.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "PasswordResetStatusResponse", description = "Disponibilidade de recuperação de senha via e-mail")
public record PasswordResetStatusResponse(boolean enabled) {
}
