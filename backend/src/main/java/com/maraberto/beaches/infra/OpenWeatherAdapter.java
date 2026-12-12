package com.maraberto.beaches.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maraberto.beaches.api.BeachWeatherResponse.CurrentWeather;
import com.maraberto.beaches.api.BeachWeatherResponse.WeatherForecastSlot;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * Adaptador OpenWeather usando {@code /data/2.5/forecast?cnt=8} para obter
 * condição atual e previsão de 24h (a cada 3h) em apenas 1 requisição por área.
 */
@Component
class OpenWeatherAdapter implements WeatherProviderPort {

    private static final Duration TIMEOUT = Duration.ofSeconds(4);

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    OpenWeatherAdapter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .build();
    }

    @Override
    public WeatherProviderType providerType() {
        return WeatherProviderType.OPENWEATHER;
    }

    @Override
    public WeatherSnapshot fetch(double latitude, double longitude, String apiKey) {
        String encodedKey = URLEncoder.encode(apiKey, StandardCharsets.UTF_8);
        String url = String.format(
                Locale.ROOT,
                "https://api.openweathermap.org/data/2.5/forecast?lat=%.6f&lon=%.6f&cnt=8&units=metric&lang=pt_br&appid=%s",
                latitude,
                longitude,
                encodedKey);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(TIMEOUT)
                .GET()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("OpenWeather retornou HTTP " + response.statusCode());
            }
            return parse(objectMapper.readTree(response.body()));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Consulta ao OpenWeather interrompida", ex);
        } catch (IOException ex) {
            throw new IllegalStateException("Erro de rede ao consultar OpenWeather", ex);
        }
    }

    static WeatherSnapshot parse(JsonNode root) {
        JsonNode list = root.path("list");
        if (!list.isArray() || list.isEmpty()) {
            throw new IllegalStateException("Resposta do OpenWeather sem dados de previsão");
        }
        JsonNode first = list.get(0);
        CurrentWeather current = toCurrent(first);

        List<WeatherForecastSlot> slots = new ArrayList<>();
        for (int i = 1; i < list.size() && slots.size() < 4; i++) {
            slots.add(toSlot(list.get(i)));
        }
        return new WeatherSnapshot(current, List.copyOf(slots));
    }

    private static CurrentWeather toCurrent(JsonNode node) {
        JsonNode main = node.path("main");
        JsonNode wind = node.path("wind");
        JsonNode weather = node.path("weather").isArray() && !node.path("weather").isEmpty()
                ? node.path("weather").get(0)
                : null;
        return new CurrentWeather(
                nullableDouble(main, "temp"),
                nullableDouble(main, "feels_like"),
                nullableInt(main, "humidity"),
                msToKmh(nullableDouble(wind, "speed")),
                msToKmh(nullableDouble(wind, "gust")),
                nullableInt(wind, "deg"),
                null,
                weather != null ? weather.path("main").asText("") : "",
                capitalize(weather != null ? weather.path("description").asText("") : ""));
    }

    private static WeatherForecastSlot toSlot(JsonNode node) {
        JsonNode main = node.path("main");
        JsonNode wind = node.path("wind");
        JsonNode weather = node.path("weather").isArray() && !node.path("weather").isEmpty()
                ? node.path("weather").get(0)
                : null;
        long dt = node.path("dt").asLong(0L);
        Double pop = nullableDouble(node, "pop");
        return new WeatherForecastSlot(
                dt > 0 ? Instant.ofEpochSecond(dt) : null,
                nullableDouble(main, "temp"),
                pop != null ? (int) Math.round(pop * 100.0) : null,
                msToKmh(nullableDouble(wind, "speed")),
                capitalize(weather != null ? weather.path("description").asText("") : ""));
    }

    private static Double msToKmh(Double speedMs) {
        return speedMs == null ? null : Math.round(speedMs * 3.6 * 10.0) / 10.0;
    }

    private static Double nullableDouble(JsonNode node, String field) {
        JsonNode child = node.path(field);
        return child.isNumber() ? child.asDouble() : null;
    }

    private static Integer nullableInt(JsonNode node, String field) {
        JsonNode child = node.path(field);
        return child.isNumber() ? child.asInt() : null;
    }

    private static String capitalize(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.substring(0, 1).toUpperCase(Locale.ROOT) + trimmed.substring(1);
    }
}
