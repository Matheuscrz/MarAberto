package com.maraberto.occupancy.domain;

import java.util.UUID;

/**
 * Lançada quando a consulta de ocupação recebe uma área de banho inexistente (A-11).
 */
public class OccupancyBeachNotFoundException extends RuntimeException {

    public OccupancyBeachNotFoundException(UUID beachId) {
        super("Área de banho não encontrada: " + beachId);
    }
}
