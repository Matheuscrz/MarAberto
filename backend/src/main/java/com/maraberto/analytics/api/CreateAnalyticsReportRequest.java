package com.maraberto.analytics.api;

import com.maraberto.analytics.domain.HeatmapLayer;
import com.maraberto.analytics.domain.TimeGranularity;
import com.maraberto.shared.security.sanitization.SanitizationPolicy;
import com.maraberto.shared.security.sanitization.Sanitized;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * Pedido de relatório PDF assíncrono da coordenação (issue #131).
 *
 * <p>Os mesmos filtros das telas de analytics: janela, área/setor, fuso e
 * parâmetros do mapa de calor. A validação de faixa/célula/natureza é a mesma
 * do {@code AnalyticsService}.
 */
@Schema(name = "CreateAnalyticsReportRequest",
        description = "Solicita a geração assíncrona de um relatório PDF com todos os blocos analíticos")
public record CreateAnalyticsReportRequest(
        @Schema(description = "Início inclusivo (ISO-8601 UTC); padrão: 30 dias antes de 'to'")
        Instant from,
        @Schema(description = "Fim exclusivo (ISO-8601 UTC); padrão: agora")
        Instant to,
        @Schema(description = "Área de banho (opcional)")
        UUID beachId,
        @Schema(description = "Setor (opcional)")
        UUID sectorId,
        @Schema(description = "Fuso IANA (padrão: America/Sao_Paulo)")
        @Sanitized(value = SanitizationPolicy.PLAIN_TEXT, maxLength = 64)
        String tz,
        @Schema(description = "Granularidade das séries; padrão derivado da janela")
        TimeGranularity granularity,
        @Schema(description = "Camada do mapa de calor (padrão: OCCURRENCES)")
        HeatmapLayer heatmapLayer,
        @Schema(description = "Natureza das ocorrências no mapa de calor")
        @Sanitized(value = SanitizationPolicy.PLAIN_TEXT, maxLength = 32)
        String heatmapNature,
        @Schema(description = "Tamanho da célula do mapa de calor em metros (padrão: 150)")
        Integer cellMeters) {
}
