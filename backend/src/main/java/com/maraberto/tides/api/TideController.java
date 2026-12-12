package com.maraberto.tides.api;

import com.maraberto.tides.application.TideService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Consulta pública da tábua de marés por área de banho (RF03). */
@RestController
@RequestMapping("/api/v1/tides")
@Tag(name = "Marés", description = "Tábua de marés do porto de referência próximo à praia")
public class TideController {

    private final TideService tideService;

    public TideController(TideService tideService) {
        this.tideService = tideService;
    }

    @GetMapping("/beaches/{beachId}")
    @Operation(summary = "Consultar tábua de marés do dia para a praia")
    public ResponseEntity<BeachTideResponse> beachTides(@PathVariable UUID beachId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(30)).cachePublic())
                .body(tideService.getBeachTides(beachId));
    }
}
