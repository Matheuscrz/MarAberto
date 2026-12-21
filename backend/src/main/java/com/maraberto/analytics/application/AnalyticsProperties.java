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

    // ------------------------------------------------------------------------
    // Relatórios PDF assíncronos (issue #131)
    // ------------------------------------------------------------------------

    /** Bucket do object storage onde os PDFs são gravados (mesmo Garage da mídia). */
    private String reportBucket = "media-public";

    /** Prefixo das chaves dos relatórios dentro do bucket. */
    private String reportPrefix = "analytics-reports";

    /** Retenção padrão do PDF no storage antes de expirar. */
    private Duration reportRetention = Duration.ofDays(30);

    /** Após expirar, quanto tempo a linha permanece no histórico antes do expurgo. */
    private Duration reportTerminalRetention = Duration.ofDays(7);

    /** Habilita o worker e o job de limpeza dos relatórios. */
    private boolean reportWorkerEnabled = true;

    /** Intervalo entre varreduras da fila de relatórios. */
    private Duration reportWorkerDelay = Duration.ofSeconds(15);

    /** Atraso inicial do worker após o boot. */
    private Duration reportWorkerInitialDelay = Duration.ofSeconds(10);

    /** Quantos relatórios o worker processa por disparo (um por vez, em série). */
    private int reportBatchSize = 1;

    /** Tentativas máximas antes de marcar o relatório como FAILED. */
    private int reportMaxAttempts = 3;

    /** Teto de execução de cada consulta do snapshot (protege o banco operacional). */
    private Duration reportStatementTimeout = Duration.ofSeconds(20);

    /** Tempo máximo de execução total do snapshot antes de abortar. */
    private Duration reportSnapshotTimeout = Duration.ofSeconds(60);

    /** Relatórios presos em PROCESSING além disso voltam para a fila. */
    private Duration reportStaleProcessing = Duration.ofMinutes(15);

    /** Teto de tamanho do PDF gerado (evita estourar memória do host de 16 GB). */
    private long reportMaxPdfBytes = 20L * 1024 * 1024;

    /** Máximo de células de mapa de calor impressas no PDF (as demais são omitidas com aviso). */
    private int reportPdfMaxHeatmapCells = 200;

    /** Máximo de pontos de série impressos por tabela do PDF. */
    private int reportPdfMaxSeriesPoints = 400;

    /** Intervalo do job de limpeza/expiração dos relatórios. */
    private Duration reportCleanupDelay = Duration.ofMinutes(10);

    /** Atraso inicial do job de limpeza. */
    private Duration reportCleanupInitialDelay = Duration.ofMinutes(3);

    /** Habilita o job de REFRESH MATERIALIZED VIEW CONCURRENTLY do rollup horário. */
    private boolean mvRefreshEnabled = true;

    /** Intervalo entre refreshes do {@code analytics_hourly_mv}. */
    private Duration mvRefreshDelay = Duration.ofMinutes(5);

    /** Atraso inicial do refresh da materialized view. */
    private Duration mvRefreshInitialDelay = Duration.ofMinutes(1);
}
