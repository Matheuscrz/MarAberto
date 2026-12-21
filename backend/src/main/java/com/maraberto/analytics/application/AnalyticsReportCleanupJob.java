package com.maraberto.analytics.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Expira PDFs vencidos (removendo o objeto do storage) e expurga o histórico
 * terminal antigo. Separado do worker de geração para não disputar o lock de
 * geração nem rodar a cada varredura da fila.
 */
@Component
@ConditionalOnProperty(
        prefix = "maraberto.analytics",
        name = "report-worker-enabled",
        havingValue = "true",
        matchIfMissing = true)
public class AnalyticsReportCleanupJob {

    private final AnalyticsReportService reportService;

    public AnalyticsReportCleanupJob(AnalyticsReportService reportService) {
        this.reportService = reportService;
    }

    @Scheduled(
            fixedDelayString = "${maraberto.analytics.report-cleanup-delay:PT10M}",
            initialDelayString = "${maraberto.analytics.report-cleanup-initial-delay:PT3M}")
    public void scheduledCleanup() {
        reportService.cleanupExpired();
    }
}
