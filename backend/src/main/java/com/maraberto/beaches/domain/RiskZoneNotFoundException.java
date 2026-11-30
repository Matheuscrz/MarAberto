package com.maraberto.beaches.domain;

import java.util.UUID;

/** Zona de risco inexistente para o identificador informado. */
public class RiskZoneNotFoundException extends RuntimeException {

    public RiskZoneNotFoundException(UUID id) {
        super("Zona de risco não encontrada: " + id);
    }
}
