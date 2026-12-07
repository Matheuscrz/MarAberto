package com.maraberto.emergency.api;

import com.maraberto.emergency.application.CreateEmergencyCallService;
import com.maraberto.emergency.application.EmergencyCallTrackingService;
import com.maraberto.shared.api.ApiProblem;
import com.maraberto.emergency.domain.EmergencyCall;
import com.maraberto.shared.security.sanitization.SanitizationPolicy;
import com.maraberto.shared.security.sanitization.Sanitized;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/emergency-calls")
@Tag(name = "Chamadas de Emergência", description = "API para chamadas de emergência")
public class EmergencyCallController {

    private final CreateEmergencyCallService createEmergencyCallService;
    private final EmergencyCallTrackingService trackingService;

    public EmergencyCallController(
            CreateEmergencyCallService createEmergencyCallService,
            EmergencyCallTrackingService trackingService) {
        this.createEmergencyCallService = createEmergencyCallService;
        this.trackingService = trackingService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
            summary = "Criar chamada de emergência",
            description = "Registra o SOS de forma idempotente antes da notificação operacional.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "201",
                    description = "Chamada de emergência criada com sucesso",
                    content = @Content(schema = @Schema(implementation = EmergencyCallResponse.class))),
            @ApiResponse(
                    responseCode = "400",
                    description = "Requisição inválida; resposta no formato RFC 9457",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class))),
            @ApiResponse(
                    responseCode = "429",
                    description = "Limite de chamados por origem excedido (RFC 9457); "
                            + "o cabeçalho Retry-After informa a espera mínima",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class))),
            @ApiResponse(
                    responseCode = "500",
                    description = "Erro inesperado; resposta no formato RFC 9457",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public EmergencyCallResponse create(
            @Valid @RequestBody CreateEmergencyCallRequest request,
            HttpServletRequest httpRequest) {
        // A origem resolvida por `server.forward-headers-strategy` é o cliente
        // real atrás do Nginx; o IP em claro nunca vira chave, log ou resposta.
        EmergencyCall call = createEmergencyCallService
                .create(new CreateEmergencyCallService.CreateEmergencyCallCommand(
                        request.clientRequestId(),
                        request.latitude(),
                        request.longitude(),
                        request.accuracyMeters(),
                        httpRequest.getRemoteAddr()));
        return EmergencyCallResponse.from(call);
    }

    @GetMapping("/{clientRequestId}")
    @Operation(
            summary = "Consultar status do SOS pela capability do cliente",
            description = "Permite à vítima acompanhar se o chamado já foi assumido ou encerrado, "
                    + "sem exigir conta (ADR-001), usando o clientRequestId (UUID v4) como capability.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "Estado atual do SOS",
                    content = @Content(schema = @Schema(implementation = EmergencyCallStatusResponse.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "Chamado não encontrado (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public EmergencyCallStatusResponse status(@PathVariable UUID clientRequestId) {
        return EmergencyCallStatusResponse.from(
                trackingService.getByClientRequestId(clientRequestId.toString()));
    }

    @PatchMapping("/{clientRequestId}/location")
    @Operation(
            summary = "Refinar posição do SOS aberto",
            description = "Atualiza a coordenada e a precisão do chamado enquanto ele ainda está "
                    + "aberto, permitindo envio rápido com posição inicial e refinamento posterior.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "Estado atualizado do SOS",
                    content = @Content(schema = @Schema(implementation = EmergencyCallStatusResponse.class))),
            @ApiResponse(
                    responseCode = "400",
                    description = "Coordenadas inválidas (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "Chamado não encontrado (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public EmergencyCallStatusResponse refineLocation(
            @PathVariable UUID clientRequestId,
            @Valid @RequestBody UpdateEmergencyLocationRequest request) {
        EmergencyCall call = trackingService.refineLocation(
                clientRequestId.toString(),
                request.latitude(),
                request.longitude(),
                request.accuracyMeters());
        return EmergencyCallStatusResponse.from(call);
    }

    @Schema(name = "CreateEmergencyCallRequest", description = "Dados mínimos para registrar um SOS")
    public record CreateEmergencyCallRequest(
            @Schema(description = "Identificador idempotente gerado pelo cliente (UUID)", example = "8d6a5a87-1c43-4af4-9b7f-9f2d5a5a4f5c",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            @NotBlank
            @Pattern(regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$",
                    message = "deve ser um UUID")
            @Sanitized(value = SanitizationPolicy.IDENTIFIER, maxLength = 64)
            String clientRequestId,
            @Schema(description = "Latitude WGS84 do pedido de socorro", example = "-10.9472",
                    minimum = "-90", maximum = "90", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
            @Schema(description = "Longitude WGS84 do pedido de socorro", example = "-37.0731",
                    minimum = "-180", maximum = "180", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,
            @Schema(description = "Precisão estimada da localização, em metros", example = "12.5", minimum = "0")
            @Positive @DecimalMax(value = "100000.0", message = "deve ser menor ou igual a 100000")
            Double accuracyMeters) {
    }

    @Schema(name = "EmergencyCallResponse", description = "Resultado do registro do SOS")
    public record EmergencyCallResponse(
            @Schema(description = "Identificador da chamada de emergência")
            UUID callId,
            @Schema(description = "Estado atual do SOS", example = "DISPATCHED")
            String status,
            @Schema(description = "Identificador idempotente recebido do cliente")
            String clientRequestId,
            @Schema(description = "Data e hora de criação em UTC")
            Instant createdAt) {

        private static EmergencyCallResponse from(EmergencyCall call) {
            return new EmergencyCallResponse(
                    call.getId(),
                    call.getStatus().name(),
                    call.getClientRequestId(),
                    call.getCreatedAt());
        }
    }

    @Schema(name = "UpdateEmergencyLocationRequest", description = "Refinamento da posição de um SOS aberto")
    public record UpdateEmergencyLocationRequest(
            @Schema(description = "Latitude WGS84 refinada", example = "-10.9472",
                    minimum = "-90", maximum = "90", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
            @Schema(description = "Longitude WGS84 refinada", example = "-37.0731",
                    minimum = "-180", maximum = "180", requiredMode = Schema.RequiredMode.REQUIRED)
            @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,
            @Schema(description = "Precisão estimada da localização, em metros", example = "6.0", minimum = "0")
            @Positive @DecimalMax(value = "100000.0", message = "deve ser menor ou igual a 100000")
            Double accuracyMeters) {
    }

    @Schema(name = "EmergencyCallStatusResponse", description = "Acompanhamento de status do SOS pela vítima")
    public record EmergencyCallStatusResponse(
            @Schema(description = "Identificador da chamada de emergência")
            UUID callId,
            @Schema(description = "Estado atual do SOS", example = "ACKNOWLEDGED")
            String status,
            @Schema(description = "Identificador idempotente recebido do cliente")
            String clientRequestId,
            @Schema(description = "Precisão atual registrada em metros")
            Double accuracyMeters,
            @Schema(description = "Instante em que um guarda-vidas assumiu o chamado (UTC)")
            Instant acknowledgedAt,
            @Schema(description = "Data e hora de criação em UTC")
            Instant createdAt,
            @Schema(description = "Data e hora da última atualização em UTC")
            Instant updatedAt) {

        private static EmergencyCallStatusResponse from(EmergencyCall call) {
            return new EmergencyCallStatusResponse(
                    call.getId(),
                    call.getStatus().name(),
                    call.getClientRequestId(),
                    call.getAccuracyMeters(),
                    call.getAcknowledgedAt(),
                    call.getCreatedAt(),
                    call.getUpdatedAt());
        }
    }
}
