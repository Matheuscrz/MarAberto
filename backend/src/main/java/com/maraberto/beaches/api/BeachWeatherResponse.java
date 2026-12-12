package com.maraberto.beaches.api;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * Condições climáticas e recomendações para uma área de banho (RF30).
 *
 * <p>Quando o recurso não está habilitado pela TI ou ainda não possui leitura,
 * {@code available} é {@code false} para degradação graciosa no cliente.
 */
@Schema(description = "Condições meteorológicas normalizadas de uma área de banho")
public record BeachWeatherResponse(
        boolean enabled,
        boolean available,
        boolean stale,
        WeatherProviderType provider,
        Instant fetchedAt,
        Instant expiresAt,
        CurrentWeather current,
        List<WeatherForecastSlot> forecast,
        List<String> recommendations) {

    public static BeachWeatherResponse disabled() {
        return new BeachWeatherResponse(false, false, false, null, null, null, null, List.of(), List.of());
    }

    public static BeachWeatherResponse unavailable(WeatherProviderType provider) {
        return new BeachWeatherResponse(true, false, false, provider, null, null, null, List.of(), List.of());
    }

    public record CurrentWeather(
            Double temperatureC,
            Double feelsLikeC,
            Integer humidityPercent,
            Double windSpeedKmh,
            Double windGustKmh,
            Integer windDirectionDeg,
            Double uvIndex,
            String conditionCode,
            String conditionLabel) {}

    public record WeatherForecastSlot(
            Instant time,
            Double temperatureC,
            Integer precipitationProbabilityPercent,
            Double windSpeedKmh,
            String conditionLabel) {}
}
