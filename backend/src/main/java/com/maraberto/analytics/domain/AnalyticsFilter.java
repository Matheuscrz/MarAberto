package com.maraberto.analytics.domain;

import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

/**
 * Filtro normalizado e validado para consultas do módulo analytics.
 *
 * @param from         início inclusivo da janela
 * @param to           fim exclusivo da janela
 * @param beachId      filtro opcional de área de banho
 * @param sectorId     filtro opcional de setor operacional
 * @param timezone     fuso IANA para truncamentos e perfis horários
 * @param requesterId  identificador do usuário autenticado (para {@code user_beach_scopes})
 * @param unrestricted verdadeiro para {@code ADMIN} (sem filtro por escopo de praia)
 */
public record AnalyticsFilter(
        Instant from,
        Instant to,
        UUID beachId,
        UUID sectorId,
        ZoneId timezone,
        UUID requesterId,
        boolean unrestricted) {

    public String timezoneId() {
        return timezone.getId();
    }
}
