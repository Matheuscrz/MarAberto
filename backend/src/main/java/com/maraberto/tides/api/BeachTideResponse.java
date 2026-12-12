package com.maraberto.tides.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/** Tábua de marés do dia para uma área de banho costeira (RF03 / Tábua de Maré API). */
@Schema(description = "Tábua de marés do porto mais próximo da área de banho")
public record BeachTideResponse(
        boolean available,
        boolean stale,
        String harborName,
        String state,
        String institution,
        Double meanLevelMeters,
        Instant fetchedAt,
        List<TideEvent> events) {

    public static BeachTideResponse unavailable() {
        return new BeachTideResponse(false, false, null, null, null, null, null, List.of());
    }

    public record TideEvent(
            String time,
            double levelMeters,
            String type) {}
}
