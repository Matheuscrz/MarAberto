package com.maraberto.beaches.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maraberto.beaches.api.BeachWeatherResponse.CurrentWeather;
import com.maraberto.beaches.api.WeatherProviderType;
import com.maraberto.beaches.application.WeatherProviderPort;
import com.maraberto.beaches.application.WeatherSnapshot;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/** Adaptador para Google Weather API (currentConditions:lookup). */
@Component
class GoogleWeatherAdapter implements WeatherProviderPort {

    private static final Duration TIMEOUT = Duration.ofSeconds(4);

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    GoogleWeatherAdapter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .build();
    }

    @Override
    public WeatherProviderType providerType() {
        return WeatherProviderType.GOOGLE_WEATHER;
    }

    @Override
    public WeatherSnapshot fetch(double latitude, double longitude, String apiKey) {
        String encodedKey = URLEncoder.encode(apiKey, StandardCharsets.UTF_8);
        String url = String.format(
                Locale.ROOT,
                "https://weather.googleapis.com/v1/currentConditions:lookup?key=%s&location.latitude=%.6f&location.longitude=%.6f&languageCode=pt-BR",
                encodedKey,
                latitude,
                longitude);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(TIMEOUT)
                .GET()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Google Weather retornou HTTP " + response.statusCode());
            }
            return parse(objectMapper.readTree(response.body()));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Consulta ao Google Weather interrompida", ex);
        } catch (IOException ex) {
            throw new IllegalStateException("Erro de rede ao consultar Google Weather", ex);
        }
    }

    static WeatherSnapshot parse(JsonNode root) {
        Double temp = nullableDouble(root.path("temperature"), "degrees");
        Double feelsLike = nullableDouble(root.path("feelsLikeTemperature"), "degrees");
        Integer humidity = nullableInt(root, "relativeHumidity");
        JsonNode wind = root.path("wind");
        Double windSpeed = nullableDouble(wind.path("speed"), "value");
        Double windGust = nullableDouble(wind.path("gust"), "value");
        Integer windDeg = nullableInt(wind.path("direction"), "degrees");
        Double uv = nullableDouble(root, "uvIndex");

        JsonNode cond = root.path("weatherCondition");
        String code = cond.path("type").asText("");
        String label = cond.path("description").path("text").asText("");

        CurrentWeather current = new CurrentWeather(
                temp,
                feelsLike,
                humidity,
                windSpeed,
                windGust,
                windDeg,
                uv,
                code,
                label);
        return new WeatherSnapshot(current, List.of());
    }

    private static Double nullableDouble(JsonNode node, String field) {
        JsonNode child = node.path(field);
        return child.isNumber() ? child.asDouble() : null;
    }

    private static Integer nullableInt(JsonNode node, String field) {
        JsonNode child = node.path(field);
        return child.isNumber() ? child.asInt() : null;
    }
}
