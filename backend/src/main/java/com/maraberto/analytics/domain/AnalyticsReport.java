package com.maraberto.analytics.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * Relatório PDF assíncrono da coordenação (issue #131).
 *
 * <p>Os parâmetros e o rótulo do escopo ficam congelados no pedido. O arquivo
 * fica em object storage (Garage/S3) sob {@code storageBucket}/{@code storageKey}
 * e a linha é apenas o metadado de fila e histórico.
 */
public record AnalyticsReport(
        UUID id,
        UUID requestedBy,
        ReportStatus status,
        Instant periodFrom,
        Instant periodTo,
        String timezone,
        UUID beachId,
        UUID sectorId,
        String scopeLabel,
        boolean unrestricted,
        TimeGranularity granularity,
        HeatmapLayer heatmapLayer,
        String heatmapNature,
        int heatmapCellMeters,
        String storageBucket,
        String storageKey,
        String contentType,
        Long sizeBytes,
        String filename,
        int attempts,
        String errorMessage,
        Instant createdAt,
        Instant startedAt,
        Instant completedAt,
        Instant expiresAt) {

    public AnalyticsReport {
        if (id == null) {
            throw new IllegalArgumentException("id é obrigatório");
        }
        if (requestedBy == null) {
            throw new IllegalArgumentException("requestedBy é obrigatório");
        }
        if (status == null) {
            throw new IllegalArgumentException("status é obrigatório");
        }
        if (periodFrom == null || periodTo == null || !periodFrom.isBefore(periodTo)) {
            throw new IllegalArgumentException("período inválido");
        }
        if (timezone == null || timezone.isBlank()) {
            throw new IllegalArgumentException("timezone é obrigatório");
        }
        if (granularity == null) {
            throw new IllegalArgumentException("granularity é obrigatória");
        }
        if (heatmapLayer == null) {
            throw new IllegalArgumentException("heatmapLayer é obrigatório");
        }
        if (storageBucket == null || storageBucket.isBlank()) {
            throw new IllegalArgumentException("storageBucket é obrigatório");
        }
        if (storageKey == null || storageKey.isBlank()) {
            throw new IllegalArgumentException("storageKey é obrigatória");
        }
        if (filename == null || filename.isBlank()) {
            throw new IllegalArgumentException("filename é obrigatório");
        }
    }

    public boolean terminal() {
        return status == ReportStatus.READY
                || status == ReportStatus.FAILED
                || status == ReportStatus.EXPIRED;
    }
}
