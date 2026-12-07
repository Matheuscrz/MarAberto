package com.maraberto.beaches.api;

import com.maraberto.beaches.application.BathingAreaCatalogService;
import com.maraberto.beaches.application.RiskZoneManagementService;
import com.maraberto.shared.api.ApiProblem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administração operacional de zonas de risco (coordenação e guarda-vidas).
 *
 * <p>Permite listar todas as zonas (inclusive inativas ou vencidas), cadastrar
 * novas áreas delimitadas no mapa, editar, ativar/desativar, confirmar em campo
 * e excluir registros.
 */
@RestController
@RequestMapping("/api/v1/operations/risk-zones")
@PreAuthorize("hasAnyRole('LIFEGUARD', 'COORDINATOR', 'ADMIN')")
@Tag(name = "Riscos (Operação)", description = "Gestão de zonas de risco por coordenação e guarda-vidas")
@SecurityRequirement(name = "bearerAuth")
public class RiskZoneManagementController {

    private final RiskZoneManagementService service;
    private final BathingAreaCatalogService catalogService;

    public RiskZoneManagementController(
            RiskZoneManagementService service,
            BathingAreaCatalogService catalogService) {
        this.service = service;
        this.catalogService = catalogService;
    }

    @GetMapping
    @Operation(summary = "Listar zonas de risco (incluindo inativas e vencidas)")
    @ApiResponse(responseCode = "200", description = "Lista de zonas",
            content = @Content(array = @ArraySchema(
                    schema = @Schema(implementation = RiskZoneView.class))))
    public List<RiskZoneView> list(@RequestParam(required = false) UUID beachId) {
        return service.list(beachId);
    }

    @GetMapping("/beaches")
    @Operation(summary = "Listar áreas de banho ativas para seleção em formulário")
    @ApiResponse(responseCode = "200", description = "Áreas ativas",
            content = @Content(array = @ArraySchema(
                    schema = @Schema(implementation = BathingAreaOption.class))))
    public List<BathingAreaOption> beaches() {
        return catalogService.activeAreas();
    }

    @PostMapping
    @Operation(summary = "Cadastrar nova zona de risco")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Zona criada"),
            @ApiResponse(responseCode = "400", description = "Dados ou polígono inválidos",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class))),
            @ApiResponse(responseCode = "404", description = "Área de banho não encontrada",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public ResponseEntity<RiskZoneView> create(
            @Valid @RequestBody RiskZoneRequest request,
            Authentication authentication) {
        RiskZoneView created = service.create(request, actorOf(authentication));
        return ResponseEntity
                .created(URI.create("/api/v1/operations/risk-zones/" + created.id()))
                .body(created);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Atualizar zona de risco")
    public RiskZoneView update(
            @PathVariable UUID id,
            @Valid @RequestBody RiskZoneRequest request,
            Authentication authentication) {
        return service.update(id, request, actorOf(authentication));
    }

    @PatchMapping("/{id}/active")
    @Operation(summary = "Ativar ou desativar zona de risco")
    public RiskZoneView setActive(
            @PathVariable UUID id,
            @Valid @RequestBody RiskZoneActiveRequest request,
            Authentication authentication) {
        return service.setActive(id, request.active(), actorOf(authentication));
    }

    @PostMapping("/{id}/confirm")
    @Operation(summary = "Confirmar zona de risco em campo")
    public RiskZoneView confirm(@PathVariable UUID id, Authentication authentication) {
        return service.confirm(id, actorOf(authentication));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('COORDINATOR', 'ADMIN')")
    @Operation(summary = "Excluir zona de risco")
    public ResponseEntity<Void> delete(@PathVariable UUID id, Authentication authentication) {
        service.delete(id, actorOf(authentication));
        return ResponseEntity.noContent().build();
    }

    private static RiskZoneManagementService.Actor actorOf(Authentication authentication) {
        if (authentication == null) {
            return null;
        }
        UUID userId = UUID.fromString(authentication.getName());
        boolean admin = authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        boolean coordinator = authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_COORDINATOR".equals(a.getAuthority()));
        return new RiskZoneManagementService.Actor(userId, admin, coordinator);
    }
}
