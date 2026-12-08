package com.maraberto.beaches.application;

import com.maraberto.beaches.api.PublicSearchHit;
import java.util.List;

/**
 * Porta de busca tolerante a erros de digitação e acentuação (ADR-014, RF37).
 */
public interface SearchPort {

    List<PublicSearchHit> searchPublic(String query, Double latitude, Double longitude, int limit);
}
