package com.maraberto.beaches.api;

import java.util.Optional;
import java.util.UUID;

/** Porta pública do módulo {@code beaches} para consulta de localização de uma área de banho. */
public interface BeachLocationLookup {

    Optional<BeachGeoInfo> findGeoInfo(UUID beachId);
}
