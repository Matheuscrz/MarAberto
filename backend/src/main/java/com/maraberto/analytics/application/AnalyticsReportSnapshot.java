package com.maraberto.analytics.application;

import com.maraberto.analytics.api.AnalyticsViews.CoverageGapsView;
import com.maraberto.analytics.api.AnalyticsViews.DailyRollupPoint;
import com.maraberto.analytics.api.AnalyticsViews.FlagsHistoryView;
import com.maraberto.analytics.api.AnalyticsViews.HeatmapView;
import com.maraberto.analytics.api.AnalyticsViews.OccupancyCurveView;
import com.maraberto.analytics.api.AnalyticsViews.OccurrencesAnalyticsView;
import com.maraberto.analytics.api.AnalyticsViews.OverviewView;
import com.maraberto.analytics.api.AnalyticsViews.SosResponseView;
import java.time.Instant;
import java.util.List;

/**
 * Fotografia consistente de todos os blocos analíticos de um relatório.
 *
 * <p>É capturada numa única transação {@code REPEATABLE READ} somente leitura,
 * com {@code statement_timeout} curto, para que todos os números do PDF venham
 * do mesmo instante lógico mesmo sob escrita contínua no banco operacional.
 */
public record AnalyticsReportSnapshot(
        OverviewView overview,
        SosResponseView sosResponse,
        OccurrencesAnalyticsView occurrences,
        CoverageGapsView coverageGaps,
        HeatmapView heatmap,
        FlagsHistoryView flagsHistory,
        OccupancyCurveView occupancyCurve,
        List<DailyRollupPoint> dailyRollup,
        Instant capturedAt) {
}
