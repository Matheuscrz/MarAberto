package com.maraberto.occupancy.api;

import com.maraberto.occupancy.application.BeachOccupancy;
import com.maraberto.occupancy.application.OccupancyEstimate;
import com.maraberto.occupancy.application.OccupancyRateLimiter;
import com.maraberto.occupancy.application.OccupancyService;
import com.maraberto.shared.api.ApiProblem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Indicador de ocupação anônimo e aproximado (RF10).
 *
 * <p>A posição só é usada para achar o setor: o servidor não devolve nem grava
 * coordenada. Abaixo da amostra mínima a resposta é "dados insuficientes"
 * (RN06), o que também protege a privacidade de praias vazias.
 */
@RestController
@RequestMapping("/api/v1/occupancy")
@Tag(name = "Ocupação", description = "Indicador anônimo de ocupação por área de banho")
public class OccupancyController {

    private final OccupancyService service;
    private final OccupancyRateLimiter rateLimiter;

    public OccupancyController(
            OccupancyService service,
            OccupancyRateLimiter rateLimiter) {
        this.service = service;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/samples")
    @Operation(
            summary = "Registrar presença anônima",
            description = "Resolve o setor pela posição, grava uma amostra anônima e devolve a "
                    + "faixa atualizada. Fora de uma área mapeada responde 204 sem gravar nada.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Amostra registrada"),
            @ApiResponse(responseCode = "204", description = "Fora de uma área de banho mapeada"),
            @ApiResponse(responseCode = "400", description = "Amostra inválida (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class))),
            @ApiResponse(responseCode = "429", description = "Limite de amostras por IP excedido (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public ResponseEntity<OccupancyEstimate> sample(
            @Valid @RequestBody OccupancySampleRequest request,
            HttpServletRequest httpRequest) {
        rateLimiter.check(httpRequest.getRemoteAddr());
        return service.record(request.latitude(), request.longitude(), request.token())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/beaches/{beachId}")
    @Operation(
            summary = "Ocupação da área e dos setores",
            description = "Janela móvel de 15 min; sem amostra mínima nem observação de campo vigente "
                    + "devolve dados insuficientes na área e no setor. A faixa da área é a união das "
                    + "amostras, nunca a soma das faixas por setor: quem está na fronteira conta nos dois setores.")
    @ApiResponse(responseCode = "200", description = "Faixa de ocupação atual")
    public BeachOccupancy estimate(@PathVariable UUID beachId) {
        return service.occupancy(beachId);
    }

    @PostMapping("/observations")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
            summary = "Registrar lotação observada em campo",
            description = "Permite ao guarda-vidas ou à coordenação registrar em poucos toques a "
                    + "faixa de lotação observada na praia ou setor (verdade de campo com validade padrão de 60 min).")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Observação registrada"),
            @ApiResponse(responseCode = "400", description = "Payload inválido (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class))),
            @ApiResponse(responseCode = "404", description = "Área de banho não encontrada (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public BeachOccupancy recordObservation(
            @Valid @RequestBody OccupancyObservationRequest request,
            Authentication authentication) {
        UUID recordedBy = UUID.fromString(authentication.getName());
        return service.recordFieldObservation(
                request.beachId(),
                request.sectorId(),
                request.level(),
                recordedBy);
    }
}
