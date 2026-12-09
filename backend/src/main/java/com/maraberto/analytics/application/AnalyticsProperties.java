package com.maraberto.analytics.application;

import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Parâmetros operacionais do módulo de analytics da coordenação.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "maraberto.analytics")
public class AnalyticsProperties {

    /** Janela padrão quando {@code from}/{@code to} não são informados. */
    private int defaultRangeDays = 30;

    /** Intervalo máximo permitido por consulta para proteger o banco operacional. */
    private int maxRangeDays = 366;

    /** Fuso horário padrão para agrupamentos diários/horários. */
    private String defaultTimezone = "America/Sao_Paulo";

    /** Tamanho padrão da célula do mapa de calor (metros). */
    private int heatmapDefaultCellMeters = 150;

    /** Menor célula permitida (preserva privacidade — RF16/RN17). */
    private int heatmapMinCellMeters = 100;

    /** Maior célula permitida. */
    private int heatmapMaxCellMeters = 2000;

    /** Limite de células devolvidas por consulta de mapa de calor. */
    private int heatmapMaxCells = 5000;

    /** Habilita o job periódico de rollup horário de ocupação. */
    private boolean occupancyRollupEnabled = true;

    /** Intervalo entre execuções do rollup de ocupação. */
    private Duration occupancyRollupDelay = Duration.ofMinutes(15);

    /** Atraso inicial do job após o boot. */
    private Duration occupancyRollupInitialDelay = Duration.ofMinutes(2);

    /** Quantas horas anteriores o rollup reprocessa para garantir consistência. */
    private int occupancyRollupLookbackHours = 2;

    /** Mínimo de amostras distintas (k-anonimato) para registrar nível no rollup. */
    private int occupancyMinimumSample = 5;

    /** Limiar de amostras distintas por hora para classificação MODERATE. */
    private int occupancyModerateThreshold = 10;

    /** Limiar de amostras distintas por hora para classificação HIGH. */
    private int occupancyHighThreshold = 25;

    /** Limiar de amostras distintas por hora para classificação EXTREME. */
    private int occupancyExtremeThreshold = 50;
}
