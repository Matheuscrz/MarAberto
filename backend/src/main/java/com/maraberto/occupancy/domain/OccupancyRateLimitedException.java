package com.maraberto.occupancy.domain;

/**
 * Lançada quando uma origem excede o limite de amostras de ocupação na janela
 * configurada (A-02: impede manipulação da faixa com múltiplos tokens do mesmo IP).
 */
public class OccupancyRateLimitedException extends RuntimeException {

    private final long retryAfterSeconds;

    public OccupancyRateLimitedException(long retryAfterSeconds) {
        super("Limite de amostras de ocupação excedido para esta origem.");
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
