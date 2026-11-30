package com.maraberto.beaches.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/** Liga/desliga a exibição de uma zona de risco sem apagar o histórico. */
@Schema(name = "RiskZoneActiveRequest", description = "Estado operacional da zona")
public record RiskZoneActiveRequest(
        @NotNull
        @Schema(description = "true para exibir no mapa; false para ocultar")
        Boolean active) {
}
