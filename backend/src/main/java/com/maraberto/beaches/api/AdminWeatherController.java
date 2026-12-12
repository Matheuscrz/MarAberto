package com.maraberto.beaches.api;

import com.maraberto.beaches.application.WeatherService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Configuração da integração meteorológica pela TI (`/admin/clima`).
 *
 * <p>Permite habilitar ou desabilitar o recurso, escolher o provedor
 * (OpenWeather ou Google Weather), salvar o token cifrado e controlar o TTL
 * de cache e o teto diário de consultas.
 */
@RestController
@RequestMapping("/api/v1/admin/weather-config")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Clima (TI)", description = "Configuração de provedor, token e cota diária do clima")
@SecurityRequirement(name = "bearerAuth")
public class AdminWeatherController {

    private final WeatherService weatherService;

    public AdminWeatherController(WeatherService weatherService) {
        this.weatherService = weatherService;
    }

    @GetMapping
    @Operation(summary = "Consultar configuração de clima e consumo diário")
    public AdminWeatherConfigResponse getConfig() {
        return weatherService.getAdminConfig();
    }

    @PutMapping
    @Operation(summary = "Atualizar configuração de clima e token da API")
    public AdminWeatherConfigResponse updateConfig(
            @Valid @RequestBody AdminWeatherConfigRequest request,
            Authentication authentication) {
        UUID actorId = parseActorId(authentication);
        return weatherService.updateAdminConfig(request, actorId);
    }

    private static UUID parseActorId(Authentication authentication) {
        if (authentication == null || authentication.getName() == null) {
            return null;
        }
        try {
            return UUID.fromString(authentication.getName());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
