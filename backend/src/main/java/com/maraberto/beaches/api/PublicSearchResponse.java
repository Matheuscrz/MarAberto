package com.maraberto.beaches.api;

import java.util.List;

/**
 * Resposta da busca pública de áreas de banho e setores.
 */
public record PublicSearchResponse(
        String query,
        List<PublicSearchHit> results) {
}
