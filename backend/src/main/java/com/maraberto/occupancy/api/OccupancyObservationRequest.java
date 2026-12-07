package com.maraberto.occupancy.api;

import com.maraberto.occupancy.domain.OccupancyLevel;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

@Schema(name = "OccupancyObservationRequest",
        description = "Registro rápido de lotação observada em campo pelo guarda-vidas")
public record OccupancyObservationRequest(
        @Schema(description = "Identificador da área de banho")
        @NotNull UUID beachId,
        @Schema(description = "Identificador do setor (opcional; se omitido, aplica à área inteira)")
        UUID sectorId,
        @Schema(description = "Faixa de lotação observada em campo")
        @NotNull OccupancyLevel level) {
}
