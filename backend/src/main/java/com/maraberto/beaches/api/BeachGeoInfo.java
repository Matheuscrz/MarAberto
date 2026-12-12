package com.maraberto.beaches.api;

import java.util.UUID;

/** Coordenadas representativas e UF de uma área de banho para consulta por outros módulos. */
public record BeachGeoInfo(
        UUID id,
        String stateCode,
        double latitude,
        double longitude) {}
