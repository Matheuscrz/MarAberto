package com.maraberto.analytics.api;

import com.maraberto.analytics.domain.AnalyticsReport;
import com.maraberto.analytics.domain.HeatmapLayer;
import com.maraberto.analytics.domain.ReportStatus;
import com.maraberto.analytics.domain.TimeGranularity;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * Estado público de um relatório PDF assíncrono. Nunca expõe chave do storage
 * nem caminho interno do bucket; o download passa pelo endpoint autenticado.
 */
@Schema(name = "AnalyticsReportView",
        description = "Metadados e estado de um relatório PDF da coordenação")
public record AnalyticsReportView(
        UUID id,
        ReportStatus status,
        Instant periodFrom,
        Instant periodTo,
        String timezone,
        UUID beachId,
        UUID sectorId,
        String scopeLabel,
        TimeGranularity granularity,
        HeatmapLayer heatmapLayer,
        String heatmapNature,
        int heatmapCellMeters,
        Long sizeBytes,
        String filename,
        int attempts,
        String errorMessage,
        Instant createdAt,
        Instant startedAt,
        Instant completedAt,
        Instant expiresAt,
        @Schema(description = "Caminho autenticado de download quando o status é READY")
        String downloadUrl) {

    public static AnalyticsReportView from(AnalyticsReport report) {
        return new AnalyticsReportView(
                report.id(),
                report.status(),
                report.periodFrom(),
                report.periodTo(),
                report.timezone(),
                report.beachId(),
                report.sectorId(),
                report.scopeLabel(),
                report.granularity(),
                report.heatmapLayer(),
                report.heatmapNature(),
                report.heatmapCellMeters(),
                report.status() == ReportStatus.READY ? report.sizeBytes() : null,
                report.filename(),
                report.attempts(),
                report.errorMessage(),
                report.createdAt(),
                report.startedAt(),
                report.completedAt(),
                report.expiresAt(),
                report.status() == ReportStatus.READY
                        ? "/api/v1/management/analytics/reports/" + report.id() + "/download"
                        : null);
    }
}
