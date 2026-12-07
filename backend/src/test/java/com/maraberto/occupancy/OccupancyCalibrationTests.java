package com.maraberto.occupancy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.maraberto.occupancy.application.BeachOccupancy;
import com.maraberto.occupancy.application.OccupancyProperties;
import com.maraberto.occupancy.application.OccupancyService;
import com.maraberto.occupancy.domain.OccupancyLevel;
import com.maraberto.occupancy.domain.OccupancySource;
import com.maraberto.occupancy.domain.OccupancyStatus;
import com.maraberto.occupancy.infra.OccupancyRepository;
import com.maraberto.shared.security.crypto.BlindIndexer;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OccupancyCalibrationTests {

    private OccupancyRepository repository;
    private OccupancyProperties properties;
    private OccupancyService service;

    @BeforeEach
    void setUp() {
        repository = mock(OccupancyRepository.class);
        BlindIndexer blindIndexer = mock(BlindIndexer.class);
        properties = new OccupancyProperties();
        service = new OccupancyService(repository, blindIndexer, properties);
    }

    @Test
    void classifiesByAppUserCountThresholdsEvenOnLarge220kSqmBeach() {
        UUID beachId = UUID.randomUUID();
        when(repository.findAreaSquareMeters(beachId)).thenReturn(Optional.of(220_000.0));
        when(repository.countDistinctTokens(eq(beachId), any())).thenReturn(30);
        when(repository.findActiveBeachObservation(eq(beachId), any())).thenReturn(Optional.empty());
        when(repository.findActiveSectorObservations(eq(beachId), any())).thenReturn(Map.of());
        when(repository.countDistinctTokensBySector(eq(beachId), any())).thenReturn(List.of());

        BeachOccupancy result = service.occupancy(beachId);

        assertThat(result.status()).isEqualTo(OccupancyStatus.ESTIMATE);
        assertThat(result.level()).isEqualTo(OccupancyLevel.HIGH);
        assertThat(result.source()).isEqualTo(OccupancySource.APP_MOVEMENT);
    }

    @Test
    void fieldObservationTakesPrecedenceOverInsufficientAppSamples() {
        UUID beachId = UUID.randomUUID();
        UUID sectorId = UUID.randomUUID();
        when(repository.findAreaSquareMeters(beachId)).thenReturn(Optional.of(220_000.0));
        when(repository.countDistinctTokens(eq(beachId), any())).thenReturn(2);
        when(repository.findActiveBeachObservation(eq(beachId), any()))
                .thenReturn(Optional.of(OccupancyLevel.EXTREME));
        when(repository.findActiveSectorObservations(eq(beachId), any()))
                .thenReturn(Map.of(sectorId, OccupancyLevel.MODERATE));
        when(repository.countDistinctTokensBySector(eq(beachId), any()))
                .thenReturn(List.of(new OccupancyRepository.SectorSample(sectorId, 1, 50_000.0)));

        BeachOccupancy result = service.occupancy(beachId);

        assertThat(result.status()).isEqualTo(OccupancyStatus.ESTIMATE);
        assertThat(result.level()).isEqualTo(OccupancyLevel.EXTREME);
        assertThat(result.source()).isEqualTo(OccupancySource.FIELD_OBSERVED);
        assertThat(result.sectors()).hasSize(1);
        assertThat(result.sectors().getFirst().level()).isEqualTo(OccupancyLevel.MODERATE);
        assertThat(result.sectors().getFirst().source()).isEqualTo(OccupancySource.FIELD_OBSERVED);
    }

    @Test
    void optionalAreaRatioModeAppliesPenetrationRate() {
        properties.setUseAreaRatio(true);
        properties.setAppPenetrationRate(0.02); // 2% app share -> 100 samples = 5000 people
        UUID beachId = UUID.randomUUID();
        // 5000 * 10 m2 = 50_000 m2 / 100_000 m2 = 0.50 -> HIGH
        when(repository.findAreaSquareMeters(beachId)).thenReturn(Optional.of(100_000.0));
        when(repository.countDistinctTokens(eq(beachId), any())).thenReturn(100);
        when(repository.findActiveBeachObservation(eq(beachId), any())).thenReturn(Optional.empty());
        when(repository.findActiveSectorObservations(eq(beachId), any())).thenReturn(Map.of());
        when(repository.countDistinctTokensBySector(eq(beachId), any())).thenReturn(List.of());

        BeachOccupancy result = service.occupancy(beachId);

        assertThat(result.level()).isEqualTo(OccupancyLevel.HIGH);
        assertThat(result.source()).isEqualTo(OccupancySource.APP_MOVEMENT);
    }
}
