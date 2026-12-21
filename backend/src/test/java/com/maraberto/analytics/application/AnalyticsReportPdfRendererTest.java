package com.maraberto.analytics.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.maraberto.analytics.api.AnalyticsViews.BeachFlagSummary;
import com.maraberto.analytics.api.AnalyticsViews.BeachOccurrenceCount;
import com.maraberto.analytics.api.AnalyticsViews.CategoryCount;
import com.maraberto.analytics.api.AnalyticsViews.CoverageGapItem;
import com.maraberto.analytics.api.AnalyticsViews.CoverageGapsView;
import com.maraberto.analytics.api.AnalyticsViews.DailyRollupPoint;
import com.maraberto.analytics.api.AnalyticsViews.FlagColorDuration;
import com.maraberto.analytics.api.AnalyticsViews.FlagDailyPoint;
import com.maraberto.analytics.api.AnalyticsViews.FlagHotspot;
import com.maraberto.analytics.api.AnalyticsViews.FlagsHistoryView;
import com.maraberto.analytics.api.AnalyticsViews.HeatmapCell;
import com.maraberto.analytics.api.AnalyticsViews.HeatmapView;
import com.maraberto.analytics.api.AnalyticsViews.OccupancyCurveView;
import com.maraberto.analytics.api.AnalyticsViews.OccupancyHourProfile;
import com.maraberto.analytics.api.AnalyticsViews.OccupancySeriesPoint;
import com.maraberto.analytics.api.AnalyticsViews.OccupancyWeekdayProfile;
import com.maraberto.analytics.api.AnalyticsViews.OccurrenceSeriesPoint;
import com.maraberto.analytics.api.AnalyticsViews.OccurrencesAnalyticsView;
import com.maraberto.analytics.api.AnalyticsViews.OverviewView;
import com.maraberto.analytics.api.AnalyticsViews.Period;
import com.maraberto.analytics.api.AnalyticsViews.SectorHotspot;
import com.maraberto.analytics.api.AnalyticsViews.SosResponseByBeach;
import com.maraberto.analytics.api.AnalyticsViews.SosResponsePoint;
import com.maraberto.analytics.api.AnalyticsViews.SosResponseSummary;
import com.maraberto.analytics.api.AnalyticsViews.SosResponseView;
import com.maraberto.analytics.domain.AnalyticsReport;
import com.maraberto.analytics.domain.HeatmapLayer;
import com.maraberto.analytics.domain.ReportStatus;
import com.maraberto.analytics.domain.TimeGranularity;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

class AnalyticsReportPdfRendererTest {

    private final AnalyticsProperties properties = new AnalyticsProperties();
    private final AnalyticsReportPdfRenderer renderer = new AnalyticsReportPdfRenderer(properties);

    @Test
    void rendersCompletePdfWithAllSectionsAndNoPii() throws IOException {
        UUID reportId = UUID.randomUUID();
        UUID requesterId = UUID.randomUUID();
        UUID beachId = UUID.randomUUID();
        UUID sectorId = UUID.randomUUID();
        Instant from = Instant.parse("2026-11-01T00:00:00Z");
        Instant to = Instant.parse("2026-11-30T23:59:59Z");
        Instant now = Instant.parse("2026-12-01T12:00:00Z");

        AnalyticsReport report = new AnalyticsReport(
                reportId,
                requesterId,
                ReportStatus.PROCESSING,
                from,
                to,
                "America/Sao_Paulo",
                null,
                null,
                "Todas as áreas de banho",
                true,
                TimeGranularity.DAY,
                HeatmapLayer.OCCURRENCES,
                null,
                150,
                "media-public",
                "analytics-reports/2026/12/" + reportId + ".pdf",
                "application/pdf",
                null,
                "relatorio-operacional-20261201.pdf",
                1,
                null,
                now,
                now,
                null,
                now.plusSeconds(3600));

        Period period = new Period(from, to, "America/Sao_Paulo", null, null);
        CoverageGapItem gap = new CoverageGapItem(
                beachId, "Praia de Teste", "Salvador", 2, 1, 0, 3,
                12.5, 0.25, 7, 2, 5, 1, 42.0, 56.0, 61.5, "HIGH");
        OverviewView overview = new OverviewView(
                period, 5, 4, 1, 1, 41.2, 88.0, 7, 2, 1, 12.5, 3, 1, 2,
                List.of(gap),
                List.of(new SectorHotspot(beachId, "Praia de Teste", sectorId, "Setor Norte", 4, 2, 1)),
                List.of(new FlagHotspot(beachId, "Praia de Teste", 3, 8.5, 20.0)));
        SosResponseView sos = new SosResponseView(
                period,
                TimeGranularity.DAY,
                new SosResponseSummary(5, 4, 3, 1, 1, 80.0, 20.0, 41.2, 30.0, 75.0, 90.0, 120.0, 165.0),
                List.of(new SosResponseByBeach(beachId, "Praia de Teste", 5, 4, 1, 1, 41.2, 88.0)),
                List.of(new SosResponsePoint(Instant.parse("2026-11-02T03:00:00Z"), 2, 2, 0, 35.0, 60.0)));
        OccurrencesAnalyticsView occurrences = new OccurrencesAnalyticsView(
                period, TimeGranularity.DAY, 7, 1, 1,
                List.of(new CategoryCount("RESCUE", 3, 42.86)),
                List.of(new CategoryCount("RESOLVED", 5, 71.43)),
                List.of(new CategoryCount("SOS_CITIZEN", 4, 57.14)),
                List.of(new BeachOccurrenceCount(beachId, "Praia de Teste", sectorId, "Setor Norte", 7, 2, 4, 1)),
                List.of(new OccurrenceSeriesPoint(Instant.parse("2026-11-02T03:00:00Z"), 3, 1, 2)));
        CoverageGapsView coverage = new CoverageGapsView(period, 12.5, 7, 1, List.of(gap));
        HeatmapView heatmap = new HeatmapView(
                period, HeatmapLayer.OCCURRENCES, null, 150, 7, 3,
                List.of(new HeatmapCell(-12.97, -38.51, 3, 1.0, null)));
        FlagsHistoryView flags = new FlagsHistoryView(
                period, 20.0,
                List.of(new FlagColorDuration("RED", 2, 10.0, 50.0),
                        new FlagColorDuration("GREEN", 1, 10.0, 50.0)),
                List.of(new BeachFlagSummary(beachId, "Praia de Teste", 3, 20.0, 100.0,
                        10.0, 0.0, 10.0, 0.0, 0.0)),
                List.of(new FlagDailyPoint(Instant.parse("2026-11-02T00:00:00Z"), 4.0, 0.0, 8.0, 0.0, 0.0)));
        OccupancyCurveView occupancy = new OccupancyCurveView(
                period, TimeGranularity.DAY,
                List.of(new OccupancySeriesPoint(Instant.parse("2026-11-02T00:00:00Z"), 58.0, "MODERATE", 12, 3)),
                List.of(new OccupancyHourProfile(10, 62.0, "MODERATE", 5)),
                List.of(new OccupancyWeekdayProfile(1, 62.0, "MODERATE", 5)));
        AnalyticsReportSnapshot snapshot = new AnalyticsReportSnapshot(
                overview,
                sos,
                occurrences,
                coverage,
                heatmap,
                flags,
                occupancy,
                List.of(new DailyRollupPoint(Instant.parse("2026-11-02T00:00:00Z"), 2, 2, 0, 0, 3, 1)),
                now);

        byte[] pdf = renderer.render(report, snapshot);

        assertThat(pdf.length).isGreaterThan(1000);
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        String text = extractText(pdf);
        assertThat(text)
                .contains("Relatório Operacional de Segurança Balnear")
                .contains("Documento consolidado para acompanhamento da coordenação")
                .contains("30/11/2026")
                .contains("Todas as áreas de banho")
                .contains("1. Resumo executivo")
                .contains("2. Tempo de resposta do SOS")
                .contains("3. Ocorrências")
                .contains("4. Cobertura operacional e déficit de guarda-vidas")
                .contains("5. Mapa de calor agregado")
                .contains("6. Histórico de bandeiras e sinalização")
                .contains("7. Curva histórica e perfil de lotação")
                .contains("8. Consolidado diário (rollup horário materializado)")
                .contains("Praia de Teste")
                .contains("Salvamento")
                .contains("Página 1")
                .contains(reportId.toString());
        assertThat(text).doesNotContain("CPF").doesNotContain("prestação de contas");
    }

    @Test
    void omitsDailyRollupWhenScopeIsSector() throws IOException {
        UUID reportId = UUID.randomUUID();
        UUID beachId = UUID.randomUUID();
        UUID sectorId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-01T12:00:00Z");
        AnalyticsReport report = new AnalyticsReport(
                reportId,
                UUID.randomUUID(),
                ReportStatus.PROCESSING,
                now.minusSeconds(86400),
                now,
                "America/Sao_Paulo",
                beachId,
                sectorId,
                "Praia de Teste · Setor Norte",
                false,
                TimeGranularity.HOUR,
                HeatmapLayer.SOS_CALLS,
                null,
                150,
                "media-public",
                "analytics-reports/2026/12/" + reportId + ".pdf",
                "application/pdf",
                null,
                "relatorio-operacional-20261201.pdf",
                1,
                null,
                now,
                now,
                null,
                now.plusSeconds(3600));
        Period period = new Period(report.periodFrom(), report.periodTo(), "America/Sao_Paulo", beachId, sectorId);
        AnalyticsReportSnapshot snapshot = new AnalyticsReportSnapshot(
                new OverviewView(period, 0, 0, 0, 0, null, null, 0, 0, 0, 0, 0, 0, 0,
                        List.of(), List.of(), List.of()),
                new SosResponseView(period, TimeGranularity.HOUR,
                        new SosResponseSummary(0, 0, 0, 0, 0, 0, 0, null, null, null, null, null, null),
                        List.of(), List.of()),
                new OccurrencesAnalyticsView(period, TimeGranularity.HOUR, 0, 0, 0,
                        List.of(), List.of(), List.of(), List.of(), List.of()),
                new CoverageGapsView(period, 0, 0, 0, List.of()),
                new HeatmapView(period, HeatmapLayer.SOS_CALLS, null, 150, 0, 0, List.of()),
                new FlagsHistoryView(period, 0, List.of(), List.of(), List.of()),
                new OccupancyCurveView(period, TimeGranularity.HOUR, List.of(), List.of(), List.of()),
                List.of(),
                now);

        byte[] pdf = renderer.render(report, snapshot);
        String text = extractText(pdf);

        assertThat(text).contains(
                "Praia de Teste · Setor Norte",
                "Consolidado materializado disponível apenas para relatórios sem filtro de setor");
    }

    private static String extractText(byte[] pdf) throws IOException {
        PdfReader reader = new PdfReader(pdf);
        try {
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            int pages = reader.getNumberOfPages();
            StringBuilder text = new StringBuilder();
            for (int page = 1; page <= pages; page++) {
                text.append(extractor.getTextFromPage(page)).append('\n');
            }
            return text.toString();
        } finally {
            reader.close();
        }
    }
}
