package com.maraberto.analytics.api;

import com.maraberto.analytics.application.AnalyticsReportService;
import com.maraberto.analytics.application.AnalyticsReportService.ReportDownload;
import com.maraberto.shared.api.ApiProblem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Relatórios PDF assíncronos da coordenação (issue #131).
 *
 * <p>Solicitar um relatório responde {@code 202 Accepted} imediatamente; a
 * geração roda em background e o PDF fica no object storage. Baixar o arquivo
 * sempre passa por aqui com autenticação, autorização e auditoria — nunca há URL
 * pública do bucket.
 */
@RestController
@RequestMapping("/api/v1/management/analytics/reports")
@PreAuthorize("hasAnyRole('COORDINATOR', 'ADMIN')")
@Tag(name = "Coordenação (relatórios)",
        description = "Solicitação, acompanhamento e download dos relatórios PDF assíncronos")
@SecurityRequirement(name = "bearerAuth")
public class ManagementAnalyticsReportController {

    private final AnalyticsReportService reportService;

    public ManagementAnalyticsReportController(AnalyticsReportService reportService) {
        this.reportService = reportService;
    }

    @PostMapping
    @Operation(
            summary = "Solicita a geração de um relatório PDF",
            description = "Valida os filtros (mesma faixa e regras do analytics), enfileira o relatório e responde 202. "
                    + "Consulte o status em GET /reports/{id}.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Relatório enfileirado"),
            @ApiResponse(responseCode = "400", description = "Filtros inválidos (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class))),
            @ApiResponse(responseCode = "403", description = "Fora da coordenação (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public ResponseEntity<AnalyticsReportView> request(
            Authentication authentication,
            @Valid @RequestBody CreateAnalyticsReportRequest request) {
        AnalyticsReportView view = reportService.request(
                request, requesterId(authentication), isAdmin(authentication));
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(view);
    }

    @GetMapping
    @Operation(
            summary = "Lista os relatórios recentes",
            description = "Coordenadores veem os próprios pedidos; ADMIN vê todos. Ordenado do mais recente para o mais antigo.")
    public ResponseEntity<List<AnalyticsReportView>> list(Authentication authentication) {
        List<AnalyticsReportView> views = reportService.list(
                requesterId(authentication), isAdmin(authentication));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(views);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consulta o estado e os metadados de um relatório")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Metadados do relatório"),
            @ApiResponse(responseCode = "404", description = "Relatório não encontrado (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public ResponseEntity<AnalyticsReportView> get(
            Authentication authentication,
            @PathVariable UUID id) {
        AnalyticsReportView view = reportService.get(
                id, requesterId(authentication), isAdmin(authentication));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(view);
    }

    @GetMapping("/{id}/download")
    @Operation(
            summary = "Baixa o PDF de um relatório pronto",
            description = "Somente quando o status é READY. O download é auditado; respostas não ficam em cache.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "PDF do relatório",
                    content = @Content(mediaType = "application/pdf")),
            @ApiResponse(responseCode = "404", description = "Relatório ou arquivo ausente (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class))),
            @ApiResponse(responseCode = "409", description = "Relatório ainda não está pronto (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class))),
            @ApiResponse(responseCode = "410", description = "Relatório expirado (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public ResponseEntity<byte[]> download(
            Authentication authentication,
            @PathVariable UUID id) {
        ReportDownload download = reportService.download(
                id, requesterId(authentication), isAdmin(authentication));
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(download.filename())
                .build();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(download.content().length)
                .body(download.content());
    }

    private static UUID requesterId(Authentication authentication) {
        return UUID.fromString(authentication.getName());
    }

    private static boolean isAdmin(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch("ROLE_ADMIN"::equals);
    }
}
