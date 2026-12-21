package com.maraberto.beaches.api;

import com.maraberto.beaches.application.BeachMapQueryService;
import com.maraberto.beaches.application.WeatherService;
import com.maraberto.beaches.application.InvalidLocationException;
import com.maraberto.shared.api.ApiProblem;
import com.maraberto.shared.ratelimit.LocalTokenBucketRateLimiter;
import com.maraberto.shared.ratelimit.RateLimitResult;
import jakarta.servlet.http.HttpServletRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mapa público de áreas de banho (RF01/RF04/RF18).
 *
 * <p>A lista é sempre por proximidade: sem posição não há lista. O raio é
 * limitado a 30 km para o banhista ver o que dá para alcançar, não o estado
 * inteiro. A geometria completa fica na projeção ({@code /map}); a lista
 * carrega só o resumo, porque é chamada a cada abertura do mapa.
 */
@RestController
@RequestMapping("/api/v1/beaches")
@Tag(name = "Praias", description = "Áreas de banho importadas do mapeamento do CBM")
public class PublicBeachController {

    private static final CacheControl MAP_CACHE =
            CacheControl.maxAge(Duration.ofSeconds(60)).cachePublic();
    private static final int MAX_SEARCH_QUERY_LENGTH = 100;
    private static final int SEARCH_RATE_LIMIT_CAPACITY = 60;
    private static final Duration SEARCH_RATE_LIMIT_WINDOW = Duration.ofMinutes(1);

    private final BeachMapQueryService queryService;
    private final WeatherService weatherService;
    private final LocalTokenBucketRateLimiter searchRateLimiter = new LocalTokenBucketRateLimiter();

    public PublicBeachController(
            BeachMapQueryService queryService,
            WeatherService weatherService) {
        this.queryService = queryService;
        this.weatherService = weatherService;
    }

    @GetMapping
    @Operation(
            summary = "Listar áreas de banho próximas",
            description = "Consulta as áreas ativas num raio de até 30 km da posição informada, "
                    + "da mais próxima para a mais distante. A resposta diz em qual área e setor "
                    + "a posição está, se estiver em uma área mapeada. A posição não é armazenada.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Áreas dentro do raio"),
            @ApiResponse(responseCode = "400", description = "Posição ou raio inválidos (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public ResponseEntity<NearbyBeaches> nearby(
            @Parameter(description = "Latitude de quem consulta", example = "-10.985")
            @RequestParam(required = false) Double lat,
            @Parameter(description = "Longitude de quem consulta", example = "-37.045")
            @RequestParam(required = false) Double lon,
            @Parameter(description = "Raio em metros, no máximo 30000", example = "30000")
            @RequestParam(defaultValue = "30000") Integer radiusM) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(60)).cachePrivate())
                .body(queryService.nearby(lat, lon, radiusM));
    }

    @GetMapping("/search")
    @Operation(
            summary = "Busca tolerante de praias e setores",
            description = "Busca áreas de banho e setores ignorando acentos, caixa e erros de "
                    + "digitação (pg_trgm). Quando latitude e longitude são informadas, ordena "
                    + "também por proximidade sem armazenar a posição.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Resultados ordenados por relevância"),
            @ApiResponse(responseCode = "400", description = "Posição inválida (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public ResponseEntity<?> search(
            @Parameter(description = "Termo de busca (praia, setor ou município)", example = "prais dos artitas")
            @RequestParam(name = "q", required = false, defaultValue = "") String query,
            @Parameter(description = "Latitude opcional para desempate por proximidade")
            @RequestParam(required = false) Double lat,
            @Parameter(description = "Longitude opcional para desempate por proximidade")
            @RequestParam(required = false) Double lon,
            @Parameter(description = "Limite de resultados (1 a 20)", example = "8")
            @RequestParam(defaultValue = "8") int limit,
            HttpServletRequest request) {
        if (query != null && query.length() > MAX_SEARCH_QUERY_LENGTH) {
            throw new InvalidLocationException(
                    "O termo de busca deve ter no máximo " + MAX_SEARCH_QUERY_LENGTH + " caracteres.");
        }
        String clientIp = request != null && request.getRemoteAddr() != null
                ? request.getRemoteAddr()
                : "unknown";
        RateLimitResult rate = searchRateLimiter.tryConsume(
                "beach-search:" + clientIp, SEARCH_RATE_LIMIT_CAPACITY, SEARCH_RATE_LIMIT_WINDOW);
        if (!rate.allowed()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .cacheControl(CacheControl.noStore())
                    .header(HttpHeaders.RETRY_AFTER, Long.toString(rate.retryAfterSeconds()))
                    .header(HttpHeaders.CONTENT_TYPE, "application/problem+json;charset=UTF-8")
                    .body(new ApiProblem(
                            "https://maraberto.org/problems/rate-limit-exceeded",
                            429,
                            "Muitas requisições",
                            "Limite temporário de buscas atingido. Aguarde alguns segundos.",
                            "/api/v1/beaches/search",
                            null));
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new PublicSearchResponse(query, queryService.search(query, lat, lon, limit)));
    }

    @GetMapping("/{beachId}")
    @Operation(
            summary = "Ficha pública da área de banho",
            description = "Devolve a área e os setores ativos na ordem do mapeamento.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Área encontrada"),
            @ApiResponse(responseCode = "404", description = "Área inexistente (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public BeachDetail detail(@PathVariable UUID beachId) {
        return queryService.detail(beachId);
    }

    @GetMapping("/{beachId}/map")
    @Operation(
            summary = "Geometria da área de banho para o mapa",
            description = "Devolve o retângulo e a geometria simplificada da área e dos setores "
                    + "ativos, com ETag por versão do mapa: repetir o request com "
                    + "If-None-Match responde 304 sem corpo. A geometria só muda quando um lote "
                    + "de importação é aplicado.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Geometria da área e dos setores",
                    headers = @Header(name = HttpHeaders.ETAG,
                            description = "Versão da geometria desta área")),
            @ApiResponse(responseCode = "304", description = "Geometria igual à do ETag enviado"),
            @ApiResponse(responseCode = "404", description = "Área inexistente (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public ResponseEntity<BeachMap> map(
            @PathVariable UUID beachId,
            @Parameter(description = "ETag devolvido em uma resposta anterior desta área")
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        String etag = queryService.etag(beachId);
        if (matches(ifNoneMatch, etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(etag)
                    .cacheControl(MAP_CACHE)
                    .build();
        }
        return ResponseEntity.ok()
                .eTag(etag)
                .cacheControl(MAP_CACHE)
                .body(queryService.map(beachId));
    }

    @GetMapping("/{beachId}/weather")
    @Operation(
            summary = "Condições climáticas da área de banho (RF30)",
            description = "Retorna clima atual, previsão resumida e recomendações com cache no backend. "
                    + "Quando o recurso está desabilitado na área de TI, retorna enabled=false.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Condições climáticas ou recurso desabilitado"),
            @ApiResponse(responseCode = "404", description = "Área de banho não encontrada (RFC 9457)",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ApiProblem.class)))
    })
    public ResponseEntity<BeachWeatherResponse> weather(@PathVariable UUID beachId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                .body(weatherService.getBeachWeather(beachId));
    }

    /**
     * Comparação tolerante do {@code If-None-Match}: aceita lista, {@code *} e
     * a forma fraca ({@code W/"..."}), sempre em relação ao nosso ETag.
     */
    private static boolean matches(String ifNoneMatch, String etag) {
        if (ifNoneMatch == null || ifNoneMatch.isBlank()) {
            return false;
        }
        for (String candidate : ifNoneMatch.split(",")) {
            String value = candidate.trim();
            if (value.equals("*") || value.equals(etag)) {
                return true;
            }
            if (value.startsWith("W/") && value.substring(2).equals(etag)) {
                return true;
            }
        }
        return false;
    }
}
