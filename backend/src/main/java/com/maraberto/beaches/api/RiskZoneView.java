package com.maraberto.beaches.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.maraberto.beaches.domain.RiskPersistence;
import com.maraberto.beaches.domain.RiskType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * Zona de risco como devolvida à gestão, incluindo inativas e vencidas.
 *
 * <p>Diferente da consulta pública, que já filtra visibilidade, esta visão
 * carrega o estado completo para a coordenação e o guarda-vidas administrarem
 * a zona (ativar, confirmar em campo ou excluir).
 */
@Schema(name = "RiskZoneView", description = "Zona de risco para gestão")
public record RiskZoneView(
        UUID id,
        UUID beachId,
        String beachName,
        String name,
        RiskType riskType,
        RiskPersistence persistence,
        String description,
        String color,
        Instant validFrom,
        Instant validUntil,
        Instant lastConfirmedAt,
        boolean active,
        JsonNode geometry) {
}
