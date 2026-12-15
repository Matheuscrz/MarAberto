package com.maraberto.beaches.application;

import com.maraberto.beaches.api.BeachWeatherResponse.CurrentWeather;
import com.maraberto.beaches.api.BeachWeatherResponse.WeatherForecastSlot;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Gera recomendações práticas de saúde e segurança balnear com base no clima atual e previsão.
 *
 * <p>Complementa (sem substituir) a bandeira hasteada pelo guarda-vidas no posto.
 */
public final class WeatherRecommendationEngine {

    private WeatherRecommendationEngine() {}

    public static List<String> recommend(CurrentWeather current, List<WeatherForecastSlot> forecast) {
        if (current == null) {
            return List.of();
        }
        List<String> recommendations = new ArrayList<>();
        String code = current.conditionCode() == null ? "" : current.conditionCode().toLowerCase(Locale.ROOT);
        String label = current.conditionLabel() == null ? "" : current.conditionLabel().toLowerCase(Locale.ROOT);

        if (code.contains("thunder") || label.contains("trovoad") || label.contains("tempestad")) {
            recommendations.add("Alerta de descargas elétricas: saia imediatamente da água e evite a faixa de areia aberta.");
        } else if (code.contains("rain") || label.contains("chuva") || hasHighRainChance(forecast)) {
            recommendations.add("Chuva prevista ou em curso: atenção à visibilidade reduzida e enxurradas na orla.");
        }

        double windKmh = current.windSpeedKmh() != null ? current.windSpeedKmh() : 0.0;
        double gustKmh = current.windGustKmh() != null ? current.windGustKmh() : 0.0;
        if (windKmh >= 35.0 || gustKmh >= 45.0) {
            recommendations.add("Vento forte na orla: maior risco de correntes de retorno; evite áreas fundas.");
        }

        if (current.uvIndex() != null && current.uvIndex() >= 8.0) {
            recommendations.add("Índice UV muito alto: use protetor solar FPS 50+, chapéu e evite exposição direta entre 10h e 16h.");
        } else if (current.uvIndex() != null && current.uvIndex() >= 6.0) {
            recommendations.add("Índice UV alto: recomenda-se uso de protetor solar, óculos e hidratação frequente.");
        } else if (isSunnyOrWarm(code, label, current.temperatureC())) {
            recommendations.add("Exposição solar elevada: use protetor solar, óculos e mantenha-se hidratado.");
        }

        if (current.temperatureC() != null && current.temperatureC() >= 32.0) {
            recommendations.add("Calor intenso: reforce a hidratação e faça pausas na sombra.");
        }

        if (recommendations.isEmpty()) {
            recommendations.add("Condições climáticas estáveis no momento. Respeite sempre a bandeira e as orientações do posto.");
        }
        return List.copyOf(recommendations);
    }

    private static boolean isSunnyOrWarm(String code, String label, Double tempC) {
        boolean clearSky = code.contains("clear")
                || label.contains("céu limpo")
                || label.contains("sol")
                || label.contains("poucas nuvens");
        return clearSky || (tempC != null && tempC >= 28.0);
    }

    private static boolean hasHighRainChance(List<WeatherForecastSlot> forecast) {
        if (forecast == null) {
            return false;
        }
        return forecast.stream()
                .anyMatch(slot -> slot.precipitationProbabilityPercent() != null
                        && slot.precipitationProbabilityPercent() >= 60);
    }
}
