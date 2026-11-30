package com.maraberto.beaches.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.maraberto.beaches.domain.RiskPersistence;
import com.maraberto.beaches.domain.RiskType;
import com.maraberto.shared.security.sanitization.SanitizationPolicy;
import com.maraberto.shared.security.sanitization.Sanitized;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

/**
 * Cadastro de uma zona de risco delimitada no mapa.
 *
 * <p>A geometria chega como {@code Polygon} GeoJSON (anel externo fechado, no
 * mínimo quatro posições). Zona {@code PERMANENT} não tem validade; zona
 * {@code SEMI_PERMANENT} exige {@code validUntil}. Corrente efêmera não entra
 * aqui: pertence à demarcação dinâmica do módulo {@code operations}.
 */
@Schema(name = "RiskZoneRequest", description = "Dados de uma zona de risco")
public record RiskZoneRequest(
        @NotNull
        @Schema(description = "Área de banho que contém a zona")
        UUID beachId,

        @NotBlank
        @Sanitized(value = SanitizationPolicy.PLAIN_TEXT, maxLength = 120)
        @Schema(description = "Nome da zona", example = "Corrente na foz do rio")
        String name,

        @NotNull
        @Schema(description = "Tipo de risco")
        RiskType riskType,

        @Sanitized(value = SanitizationPolicy.PLAIN_TEXT, maxLength = 2000)
        @Schema(description = "Descrição e orientação de segurança")
        String description,

        @NotNull
        @Schema(description = "PERMANENT (sem validade) ou SEMI_PERMANENT (com validade)")
        RiskPersistence persistence,

        @Schema(description = "Fim da validade; obrigatório para SEMI_PERMANENT")
        Instant validUntil,

        @NotNull
        @Schema(description = "Polígono GeoJSON no anel externo")
        JsonNode geometry) {
}
