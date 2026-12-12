package com.maraberto.tides.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maraberto.tides.api.BeachTideResponse.TideEvent;
import com.maraberto.tides.application.TideProviderPort;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Adaptador para a Tábua de Marés API pública (`https://tabuamare.api.br/api/v2`).
 *
 * <p>Funciona no plano gratuito anônimo (16 req/min) ou com token opcional
 * {@code maraberto.tides.tabuamare-api-key} (24 req/min).
 */
@Component
class TabuaMareAdapter implements TideProviderPort {

    private static final Duration TIMEOUT = Duration.ofSeconds(4);

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String apiKey;

    TabuaMareAdapter(
            ObjectMapper objectMapper,
            @Value("${maraberto.tides.tabuamare-api-key:}") String apiKey) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .build();
    }

    @Override
    public TideSnapshot fetch(double latitude, double longitude, String stateCode, LocalDate date) {
        String url = String.format(
                Locale.ROOT,
                "https://tabuamare.api.br/api/v2/geo-tabua-mare/%%5B%.6f,%.6f%%5D/%s/%d/%%5B%d%%5D",
                latitude,
                longitude,
                stateCode.toLowerCase(Locale.ROOT),
                date.getMonthValue(),
                date.getDayOfMonth());
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(TIMEOUT)
                .header("Accept", "application/json")
                .GET();
        if (!apiKey.isEmpty()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }
        try {
            HttpResponse<String> response = httpClient.send(
                    builder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("TabuaMare API retornou HTTP " + response.statusCode());
            }
            return parse(objectMapper.readTree(response.body()));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Consulta à TabuaMare API interrompida", ex);
        } catch (IOException ex) {
            throw new IllegalStateException("Erro de rede ao consultar TabuaMare API", ex);
        }
    }

    static TideSnapshot parse(JsonNode root) {
        JsonNode data = root.path("data");
        if (!data.isArray() || data.isEmpty()) {
            throw new IllegalStateException("Resposta da TabuaMare API sem dados de porto");
        }
        JsonNode harbor = data.get(0);
        String harborName = harbor.path("harbor_name").asText("");
        String state = harbor.path("state").asText("");
        String institution = harbor.path("data_collection_institution").asText("DHN");
        double meanLevel = harbor.path("mean_level").asDouble(1.0);

        List<TideEvent> events = new ArrayList<>();
        JsonNode months = harbor.path("months");
        if (months.isArray() && !months.isEmpty()) {
            JsonNode days = months.get(0).path("days");
            if (days.isArray() && !days.isEmpty()) {
                JsonNode hours = days.get(0).path("hours");
                if (hours.isArray()) {
                    for (JsonNode hourNode : hours) {
                        String rawHour = hourNode.path("hour").asText("");
                        String shortTime = rawHour.length() >= 5 ? rawHour.substring(0, 5) : rawHour;
                        double level = hourNode.path("level").asDouble(0.0);
                        double rounded = Math.round(level * 100.0) / 100.0;
                        String type = level >= meanLevel ? "HIGH" : "LOW";
                        events.add(new TideEvent(shortTime, rounded, type));
                    }
                }
            }
        }
        return new TideSnapshot(
                harborName,
                state,
                institution,
                Math.round(meanLevel * 100.0) / 100.0,
                List.copyOf(events));
    }
}
