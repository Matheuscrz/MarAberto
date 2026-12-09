package com.maraberto.analytics.api;

import com.maraberto.analytics.api.AnalyticsViews.CoverageGapsView;
import com.maraberto.analytics.api.AnalyticsViews.FlagsHistoryView;
import com.maraberto.analytics.api.AnalyticsViews.HeatmapView;
import com.maraberto.analytics.api.AnalyticsViews.OccupancyCurveView;
import com.maraberto.analytics.api.AnalyticsViews.OccurrencesAnalyticsView;
import com.maraberto.analytics.api.AnalyticsViews.OverviewView;
import com.maraberto.analytics.api.AnalyticsViews.SosResponseView;
import com.maraberto.analytics.application.AnalyticsService;
import com.maraberto.analytics.domain.AnalyticsFilter;
import com.maraberto.analytics.domain.HeatmapLayer;
import com.maraberto.analytics.domain.TimeGranularity;
import com.maraberto.shared.api.ApiProblem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoints de inteligência e analytics operacional da coordenação (Issue #97, RF16).
 *
 * <p>Todas as rotas são restritas a {@code COORDINATOR}/{@code ADMIN}, respeitam
 * {@code user_beach_scopes} e respondem {@code Cache-Control: no-store}.
 */
@RestController
@RequestMapping("/api/v1/management/analytics")
@PreAuthorize("hasAnyRole('COORDINATOR', 'ADMIN')")
@Tag(name = "Coordenação (analytics)",
        description = "Indicadores operacionais, déficit de cobertura, mapa de calor, bandeiras e lotação")
@SecurityRequirement(name = "bearerAuth")
public class ManagementAnalyticsController {

    private final AnalyticsService analyticsService;

    public ManagementAnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/overview")
    @Operation(
            summary = "Resumo executivo do período",
            description = "Consolida KPIs de SOS, ocorrências, horas de plantão, efetivo atual e ranking das praias mais pressionadas.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Resumo consolidado"),
            @ApiResponse(responseCode = "400", description = "Parâmetros inválidos (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class))),
            @ApiResponse(responseCode = "401", description = "Sem sessão válida (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class))),
            @ApiResponse(responseCode = "403", description = "Fora da coordenação (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public ResponseEntity<OverviewView> overview(
            Authentication authentication,
            @Parameter(description = "Início inclusivo (ISO-8601 UTC)") @RequestParam(required = false) Instant from,
            @Parameter(description = "Fim exclusivo (ISO-8601 UTC)") @RequestParam(required = false) Instant to,
            @RequestParam(required = false) UUID beachId,
            @RequestParam(required = false) UUID sectorId,
            @Parameter(description = "Fuso IANA (padrão: America/Sao_Paulo)") @RequestParam(required = false) String tz) {
        AnalyticsFilter filter = buildFilter(authentication, from, to, beachId, sectorId, tz);
        return noStore(analyticsService.overview(filter));
    }

    @GetMapping("/sos-response")
    @Operation(
            summary = "Tempo médio e percentis de resposta SOS",
            description = "Calcula média, P50, P90 e P95 de aceite (ACK) e encerramento, taxa de escalonamento e evolução temporal (exclui sondas sintéticas).")
    public ResponseEntity<SosResponseView> sosResponse(
            Authentication authentication,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) UUID beachId,
            @RequestParam(required = false) UUID sectorId,
            @RequestParam(required = false) String tz,
            @RequestParam(required = false) TimeGranularity granularity) {
        AnalyticsFilter filter = buildFilter(authentication, from, to, beachId, sectorId, tz);
        return noStore(analyticsService.sosResponse(filter, granularity));
    }

    @GetMapping("/occurrences")
    @Operation(
            summary = "Ocorrências por praia, natureza, desfecho e origem",
            description = "Distribuição completa de ocorrências operacionais e evolução temporal no período.")
    public ResponseEntity<OccurrencesAnalyticsView> occurrences(
            Authentication authentication,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) UUID beachId,
            @RequestParam(required = false) UUID sectorId,
            @RequestParam(required = false) String tz,
            @RequestParam(required = false) TimeGranularity granularity) {
        AnalyticsFilter filter = buildFilter(authentication, from, to, beachId, sectorId, tz);
        return noStore(analyticsService.occurrences(filter, granularity));
    }

    @GetMapping("/coverage-gaps")
    @Operation(
            summary = "Análise de cobertura vs. demanda (déficit de guarda-vidas)",
            description = "Cruza horas-homem de plantão, efetivo atual, ocorrências e gargalos de SOS para ranquear praias que precisam de reforço.")
    public ResponseEntity<CoverageGapsView> coverageGaps(
            Authentication authentication,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) UUID beachId,
            @RequestParam(required = false) String tz) {
        AnalyticsFilter filter = buildFilter(authentication, from, to, beachId, null, tz);
        return noStore(analyticsService.coverageGaps(filter));
    }

    @GetMapping("/heatmap")
    @Operation(
            summary = "Mapa de calor em grade espacial agregada (RF16)",
            description = "Retorna células espaciais agregadas (sem coordenadas individuais) para ocorrências, SOS, gargalos de SOS ou áreas não mapeadas.")
    public ResponseEntity<HeatmapView> heatmap(
            Authentication authentication,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) UUID beachId,
            @RequestParam(required = false) UUID sectorId,
            @RequestParam(required = false) String tz,
            @RequestParam(required = false) HeatmapLayer layer,
            @RequestParam(required = false) String nature,
            @RequestParam(required = false) Integer cellMeters) {
        AnalyticsFilter filter = buildFilter(authentication, from, to, beachId, sectorId, tz);
        return noStore(analyticsService.heatmap(filter, layer, nature, cellMeters));
    }

    @GetMapping("/flags-history")
    @Operation(
            summary = "Histórico de bandeiras e cobertura de sinalização",
            description = "Horas acumuladas por cor de bandeira, percentual de cobertura temporal por praia e série diária.")
    public ResponseEntity<FlagsHistoryView> flagsHistory(
            Authentication authentication,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) UUID beachId,
            @RequestParam(required = false) UUID sectorId,
            @RequestParam(required = false) String tz) {
        AnalyticsFilter filter = buildFilter(authentication, from, to, beachId, sectorId, tz);
        return noStore(analyticsService.flagsHistory(filter));
    }

    @GetMapping("/occupancy-curve")
    @Operation(
            summary = "Curva histórica e perfil típico de lotação",
            description = "Série temporal de ocupação e perfil por hora do dia (0–23h) e dia da semana, sobre rollup horário anônimo.")
    public ResponseEntity<OccupancyCurveView> occupancyCurve(
            Authentication authentication,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) UUID beachId,
            @RequestParam(required = false) UUID sectorId,
            @RequestParam(required = false) String tz,
            @RequestParam(required = false) TimeGranularity granularity) {
        AnalyticsFilter filter = buildFilter(authentication, from, to, beachId, sectorId, tz);
        return noStore(analyticsService.occupancyCurve(filter, granularity));
    }

    private AnalyticsFilter buildFilter(
            Authentication authentication,
            Instant from,
            Instant to,
            UUID beachId,
            UUID sectorId,
            String tz) {
        UUID requesterId = UUID.fromString(authentication.getName());
        boolean isAdmin = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch("ROLE_ADMIN"::equals);
        return analyticsService.resolveFilter(from, to, beachId, sectorId, tz, requesterId, isAdmin);
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(body);
    }
}
