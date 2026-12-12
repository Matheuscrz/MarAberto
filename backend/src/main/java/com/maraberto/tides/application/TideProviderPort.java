package com.maraberto.tides.application;

import com.maraberto.tides.api.BeachTideResponse.TideEvent;
import java.time.LocalDate;
import java.util.List;

/** Porta de saída para provedores de tábua de marés (ADR-004). */
public interface TideProviderPort {

    record TideSnapshot(
            String harborName,
            String state,
            String institution,
            Double meanLevelMeters,
            List<TideEvent> events) {}

    TideSnapshot fetch(double latitude, double longitude, String stateCode, LocalDate date);
}
