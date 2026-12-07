package com.maraberto.occupancy.domain;

/**
 * Origem da faixa de ocupação exibida ao banhista.
 */
public enum OccupancySource {
    /** Faixa derivada do movimento anônimo de usuários do aplicativo na área. */
    APP_MOVEMENT,
    /** Faixa registrada em campo por guarda-vidas ou coordenação (verdade de campo). */
    FIELD_OBSERVED
}
