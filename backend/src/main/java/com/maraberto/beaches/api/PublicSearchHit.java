package com.maraberto.beaches.api;

import com.maraberto.beaches.domain.BeachKind;
import java.util.UUID;

/**
 * Resultado individual da busca tolerante a acentos e erros de digitação.
 */
public record PublicSearchHit(
        SearchResultKind kind,
        UUID beachId,
        UUID sectorId,
        String title,
        String subtitle,
        BeachKind beachKind,
        String municipality,
        String state,
        double latitude,
        double longitude,
        Long distanceMeters,
        double score) {
}
