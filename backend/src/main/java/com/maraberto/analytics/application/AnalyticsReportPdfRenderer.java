package com.maraberto.analytics.application;

import com.maraberto.analytics.api.AnalyticsViews.BeachFlagSummary;
import com.maraberto.analytics.api.AnalyticsViews.BeachOccurrenceCount;
import com.maraberto.analytics.api.AnalyticsViews.CategoryCount;
import com.maraberto.analytics.api.AnalyticsViews.CoverageGapItem;
import com.maraberto.analytics.api.AnalyticsViews.DailyRollupPoint;
import com.maraberto.analytics.api.AnalyticsViews.FlagColorDuration;
import com.maraberto.analytics.api.AnalyticsViews.FlagDailyPoint;
import com.maraberto.analytics.api.AnalyticsViews.FlagHotspot;
import com.maraberto.analytics.api.AnalyticsViews.HeatmapCell;
import com.maraberto.analytics.api.AnalyticsViews.OccupancyHourProfile;
import com.maraberto.analytics.api.AnalyticsViews.OccupancySeriesPoint;
import com.maraberto.analytics.api.AnalyticsViews.OccupancyWeekdayProfile;
import com.maraberto.analytics.api.AnalyticsViews.OccurrenceSeriesPoint;
import com.maraberto.analytics.api.AnalyticsViews.SectorHotspot;
import com.maraberto.analytics.api.AnalyticsViews.SosResponseByBeach;
import com.maraberto.analytics.api.AnalyticsViews.SosResponsePoint;
import com.maraberto.analytics.api.AnalyticsViews.SosResponseSummary;
import com.maraberto.analytics.domain.AnalyticsReport;
import com.maraberto.analytics.domain.HeatmapLayer;
import java.io.ByteArrayOutputStream;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.PdfContentByte;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfPageEventHelper;
import org.openpdf.text.pdf.PdfWriter;
import org.openpdf.text.pdf.RGBColor;
import org.springframework.stereotype.Component;

/**
 * Renderiza o relatório PDF completo da coordenação com OpenPDF (ADR-035).
 *
 * <p>O PDF é montado em memória a partir da fotografia já capturada: nenhuma
 * consulta ao banco acontece durante o desenho. Tabelas longas (séries e
 * células do mapa de calor) são limitadas e o total omitido é informado no
 * próprio documento para manter previsível o uso de memória e o tamanho do
 * arquivo. O documento nunca inclui PII, nomes de operadores ou coordenadas
 * individuais — o mapa de calor usa apenas a grade agregada.
 */
@Component
public class AnalyticsReportPdfRenderer {

    private static final RGBColor OCEAN = new RGBColor(12, 74, 110);
    private static final RGBColor OCEAN_LIGHT = new RGBColor(232, 243, 248);
    private static final RGBColor BORDER = new RGBColor(190, 214, 224);
    private static final RGBColor TEXT = new RGBColor(23, 37, 48);
    private static final RGBColor MUTED = new RGBColor(82, 104, 118);
    private static final RGBColor DANGER = new RGBColor(153, 27, 27);

    private static final Font BODY = new Font(Font.HELVETICA, 8.5f, Font.NORMAL, TEXT);
    private static final Font BOLD = new Font(Font.HELVETICA, 8.5f, Font.BOLD, TEXT);
    private static final Font SMALL = new Font(Font.HELVETICA, 7.5f, Font.NORMAL, MUTED);
    private static final Font SMALL_BOLD = new Font(Font.HELVETICA, 7.5f, Font.BOLD, TEXT);
    private static final Font HEADER_CELL = new Font(Font.HELVETICA, 7.5f, Font.BOLD, new RGBColor(255, 255, 255));
    private static final Font SECTION = new Font(Font.HELVETICA, 12f, Font.BOLD, OCEAN);
    private static final Font TITLE = new Font(Font.HELVETICA, 18f, Font.BOLD, OCEAN);
    private static final Font SUBTITLE = new Font(Font.HELVETICA, 9.5f, Font.NORMAL, MUTED);

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");

    private final AnalyticsProperties properties;

    public AnalyticsReportPdfRenderer(AnalyticsProperties properties) {
        this.properties = properties;
    }

    public byte[] render(AnalyticsReport report, AnalyticsReportSnapshot snapshot) {
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream(64 * 1024);
            Document document = new Document(PageSize.A4, 34, 34, 54, 48);
            PdfWriter writer = PdfWriter.getInstance(document, output);
            ZoneId zone = ZoneId.of(report.timezone());
            writer.setPageEvent(new ReportPageEvent(report, zone));
            document.addTitle("Relatório operacional MarAberto");
            document.addSubject("Relatório agregado de segurança balnear");
            document.addAuthor("MarAberto");
            document.addCreator("MarAberto Analytics");

            document.open();
            renderCover(document, report, snapshot, zone);
            renderOverview(document, report, snapshot, zone);
            renderSos(document, report, snapshot);
            renderOccurrences(document, report, snapshot);
            renderCoverage(document, report, snapshot);
            renderHeatmap(document, report, snapshot);
            renderFlags(document, snapshot, zone);
            renderOccupancy(document, snapshot, zone);
            renderDailyRollup(document, report, snapshot, zone);
            document.close();
            return output.toByteArray();
        } catch (DocumentException ex) {
            throw new IllegalStateException("Falha ao renderizar o PDF do relatório", ex);
        }
    }

    private void renderCover(
            Document document,
            AnalyticsReport report,
            AnalyticsReportSnapshot snapshot,
            ZoneId zone) throws DocumentException {
        Paragraph title = new Paragraph("Relatório Operacional de Segurança Balnear", TITLE);
        title.setSpacingAfter(4);
        document.add(title);
        Paragraph subtitle = new Paragraph(
                "Documento consolidado para acompanhamento da coordenação",
                SUBTITLE);
        subtitle.setSpacingAfter(14);
        document.add(subtitle);

        List<List<String>> rows = List.of(
                List.of("Escopo territorial", report.scopeLabel()),
                List.of("Período analisado",
                        DATE_TIME.format(report.periodFrom().atZone(zone)) + " a "
                                + DATE_TIME.format(report.periodTo().minusMillis(1).atZone(zone))),
                List.of("Fuso horário", report.timezone()),
                List.of("Granularidade das séries", report.granularity().name()),
                List.of("Mapa de calor",
                        heatmapLayerLabel(report.heatmapLayer())
                                + (report.heatmapNature() == null ? "" : " · " + natureLabel(report.heatmapNature()))
                                + " · célula de " + report.heatmapCellMeters() + " m"),
                List.of("Captura dos dados", DATE_TIME.format(snapshot.capturedAt().atZone(zone))),
                List.of("Identificador do relatório", report.id().toString()));
        addTable(document, new float[]{2.2f, 5.8f}, List.of("Item", "Conteúdo"), rows, Set.of());
        addNote(document,
                "Dados agregados e anonimizados. O documento não contém dados pessoais, nomes de "
                        + "operadores nem coordenadas individuais de cidadãos (LGPD / ADR-012).");
    }

    private void renderOverview(
            Document document,
            AnalyticsReport report,
            AnalyticsReportSnapshot snapshot,
            ZoneId zone) throws DocumentException {
        section(document, "1. Resumo executivo");
        var overview = snapshot.overview();
        List<List<String>> kpis = new ArrayList<>();
        kpis.add(List.of("Chamados SOS reais", longFmt(overview.totalSosCalls())));
        kpis.add(List.of("SOS com aceite (ACK)", longFmt(overview.ackedSosCalls())));
        kpis.add(List.of("SOS sem aceite", longFmt(overview.unackedSosCalls())));
        kpis.add(List.of("SOS escalonados", longFmt(overview.escalatedSosCalls())));
        kpis.add(List.of("Tempo médio de ACK", secondsFmt(overview.avgSosAckSeconds())));
        kpis.add(List.of("P90 do tempo de ACK", secondsFmt(overview.p90SosAckSeconds())));
        kpis.add(List.of("Ocorrências registradas", longFmt(overview.totalOccurrences())));
        kpis.add(List.of("Ocorrências graves (afogamento/salvamento)", longFmt(overview.severeOccurrences())));
        kpis.add(List.of("Ocorrências com CIOSP pendente", longFmt(overview.ciospPendingOccurrences())));
        kpis.add(List.of("Horas-homem de plantão", hoursFmt(overview.totalShiftHours())));
        kpis.add(List.of("Guarda-vidas em campo no momento da captura", longFmt(overview.activeLifeguardsNow())));
        kpis.add(List.of("Sinalizações em áreas não mapeadas", longFmt(overview.unmappedSignalsCount())));
        kpis.add(List.of("Zonas de risco ativas", longFmt(overview.activeRiskZonesCount())));
        addTable(document, new float[]{4.5f, 3.5f}, List.of("Indicador", "Valor"), kpis, Set.of(1));

        subheading(document, "Praias com maior pressão operacional");
        addCoverageSummaryTable(document, overview.topPressureBeaches());

        subheading(document, "Setores com maior volume de ocorrências");
        List<List<String>> sectors = new ArrayList<>();
        for (SectorHotspot spot : overview.topSectorHotspots()) {
            sectors.add(List.of(
                    spot.beachName(),
                    spot.sectorName(),
                    longFmt(spot.occurrencesCount()),
                    longFmt(spot.severeCount()),
                    longFmt(spot.sosOriginCount())));
        }
        addTableOrEmpty(document,
                new float[]{2.6f, 2.4f, 1.1f, 1.1f, 1.1f},
                List.of("Praia", "Setor", "Ocorrências", "Graves", "Via SOS"),
                sectors,
                Set.of(2, 3, 4));

        subheading(document, "Praias com mais tempo em bandeira de risco");
        List<List<String>> flags = new ArrayList<>();
        for (FlagHotspot spot : overview.topFlagHotspots()) {
            flags.add(List.of(
                    spot.beachName(),
                    longFmt(spot.updatesCount()),
                    hoursFmt(spot.highRiskHours()),
                    hoursFmt(spot.totalHours())));
        }
        addTableOrEmpty(document,
                new float[]{3.4f, 1.4f, 1.6f, 1.6f},
                List.of("Praia", "Lançamentos", "Horas de risco", "Horas totais"),
                flags,
                Set.of(1, 2, 3));
        addNote(document, "Recorte temporal em " + report.timezone() + "; captura em "
                + DATE_TIME.format(snapshot.capturedAt().atZone(zone)) + ".");
    }

    private void renderSos(
            Document document,
            AnalyticsReport report,
            AnalyticsReportSnapshot snapshot) throws DocumentException {
        section(document, "2. Tempo de resposta do SOS");
        var sos = snapshot.sosResponse();
        SosResponseSummary s = sos.summary();
        List<List<String>> summary = new ArrayList<>();
        summary.add(List.of("Total de chamados", longFmt(s.totalCalls())));
        summary.add(List.of("Aceitos", longFmt(s.ackedCalls())));
        summary.add(List.of("Resolvidos", longFmt(s.resolvedCalls())));
        summary.add(List.of("Sem aceite", longFmt(s.unackedCalls())));
        summary.add(List.of("Escalonados", longFmt(s.escalatedCalls())));
        summary.add(List.of("Taxa de aceite", percentFmt(s.ackRatePercent())));
        summary.add(List.of("Taxa de escalonamento", percentFmt(s.escalationRatePercent())));
        summary.add(List.of("ACK médio", secondsFmt(s.avgAckSeconds())));
        summary.add(List.of("ACK P50", secondsFmt(s.p50AckSeconds())));
        summary.add(List.of("ACK P90", secondsFmt(s.p90AckSeconds())));
        summary.add(List.of("ACK P95", secondsFmt(s.p95AckSeconds())));
        summary.add(List.of("Tempo médio de atendimento", secondsFmt(s.avgResolutionSeconds())));
        summary.add(List.of("Ciclo total médio (criação até resolução)", secondsFmt(s.avgTotalSeconds())));
        addTable(document, new float[]{4.5f, 3.5f}, List.of("Indicador", "Valor"), summary, Set.of(1));

        subheading(document, "Resposta SOS por área de banho");
        List<List<String>> byBeach = new ArrayList<>();
        for (SosResponseByBeach item : sos.byBeach()) {
            byBeach.add(List.of(
                    item.beachName(),
                    longFmt(item.totalCalls()),
                    longFmt(item.ackedCalls()),
                    longFmt(item.unackedCalls()),
                    longFmt(item.escalatedCalls()),
                    secondsFmt(item.avgAckSeconds()),
                    secondsFmt(item.p90AckSeconds())));
        }
        addTableOrEmpty(document,
                new float[]{2.4f, 1.0f, 0.9f, 0.9f, 1.0f, 1.0f, 1.0f},
                List.of("Praia", "Total", "Aceitos", "Sem ACK", "Escalonados", "ACK médio", "ACK P90"),
                byBeach,
                Set.of(1, 2, 3, 4, 5, 6));

        subheading(document, "Série temporal de chamados (" + sos.granularity().name() + ")");
        addSeriesNote(document, sos.series().size(), "Série SOS");
        List<List<String>> series = new ArrayList<>();
        for (SosResponsePoint p : sos.series()) {
            series.add(List.of(
                    DATE_TIME.format(p.bucket().atZone(ZoneId.of(report.timezone()))),
                    longFmt(p.totalCalls()),
                    longFmt(p.ackedCalls()),
                    longFmt(p.escalatedCalls()),
                    secondsFmt(p.avgAckSeconds()),
                    secondsFmt(p.p90AckSeconds())));
        }
        addTableOrEmpty(document,
                new float[]{1.8f, 1.0f, 1.0f, 1.1f, 1.2f, 1.2f},
                List.of("Intervalo", "Total", "Aceitos", "Escalonados", "ACK médio", "ACK P90"),
                limitRows(series),
                Set.of(1, 2, 3, 4, 5));
    }

    private void renderOccurrences(
            Document document,
            AnalyticsReport report,
            AnalyticsReportSnapshot snapshot) throws DocumentException {
        section(document, "3. Ocorrências");
        var occ = snapshot.occurrences();
        List<List<String>> totals = List.of(
                List.of("Total de ocorrências", longFmt(occ.total())),
                List.of("Em aberto / em andamento", longFmt(occ.openCount())),
                List.of("CIOSP pendente", longFmt(occ.ciospPendingCount())));
        addTable(document, new float[]{4.5f, 3.5f}, List.of("Indicador", "Valor"), totals, Set.of(1));

        subheading(document, "Distribuição por natureza, desfecho e origem");
        List<List<String>> categories = new ArrayList<>();
        addCategories(categories, "Natureza", occ.byNature());
        addCategories(categories, "Desfecho", occ.byOutcome());
        addCategories(categories, "Origem", occ.byOrigin());
        addTableOrEmpty(document,
                new float[]{1.4f, 2.8f, 1.1f, 1.0f},
                List.of("Dimensão", "Categoria", "Contagem", "Participação"),
                categories,
                Set.of(2, 3));

        subheading(document, "Ocorrências por praia e setor");
        List<List<String>> byBeach = new ArrayList<>();
        for (BeachOccurrenceCount item : occ.byBeach()) {
            byBeach.add(List.of(
                    nullToDash(item.beachName()),
                    nullToDash(item.sectorName()),
                    longFmt(item.total()),
                    longFmt(item.severeCount()),
                    longFmt(item.sosOriginCount()),
                    longFmt(item.ciospPendingCount())));
        }
        addTableOrEmpty(document,
                new float[]{2.3f, 2.1f, 1.0f, 1.0f, 1.0f, 1.1f},
                List.of("Praia", "Setor", "Total", "Graves", "Via SOS", "CIOSP pend."),
                byBeach,
                Set.of(2, 3, 4, 5));

        subheading(document, "Série temporal de ocorrências (" + occ.granularity().name() + ")");
        addSeriesNote(document, occ.series().size(), "Série de ocorrências");
        List<List<String>> series = new ArrayList<>();
        ZoneId zone = ZoneId.of(report.timezone());
        for (OccurrenceSeriesPoint p : occ.series()) {
            series.add(List.of(
                    DATE_TIME.format(p.bucket().atZone(zone)),
                    longFmt(p.total()),
                    longFmt(p.severeCount()),
                    longFmt(p.sosOriginCount())));
        }
        addTableOrEmpty(document,
                new float[]{2.0f, 1.2f, 1.2f, 1.4f},
                List.of("Intervalo", "Total", "Graves", "Via SOS"),
                limitRows(series),
                Set.of(1, 2, 3));
    }

    private void renderCoverage(
            Document document,
            AnalyticsReport report,
            AnalyticsReportSnapshot snapshot) throws DocumentException {
        section(document, "4. Cobertura operacional e déficit de guarda-vidas");
        var coverage = snapshot.coverageGaps();
        List<List<String>> summary = List.of(
                List.of("Horas-homem de plantão", hoursFmt(coverage.totalShiftHours())),
                List.of("Ocorrências no período", longFmt(coverage.totalOccurrences())),
                List.of("SOS sem aceite ou escalonados", longFmt(coverage.totalUnackedOrEscalatedSos())),
                List.of("Áreas analisadas", longFmt(coverage.beaches().size())));
        addTable(document, new float[]{4.5f, 3.5f}, List.of("Indicador", "Valor"), summary, Set.of(1));
        addNote(document, "Pressão (0–100) combina déficit de horas de plantão, gravidade das "
                + "ocorrências, gargalos de SOS, lentidão no ACK e zonas de risco ativas.");

        List<List<String>> beaches = new ArrayList<>();
        for (CoverageGapItem item : coverage.beaches()) {
            beaches.add(List.of(
                    item.beachName(),
                    nullToDash(item.municipality()),
                    priorityLabel(item.priorityLevel()),
                    numberFmt(item.pressureIndex()),
                    hoursFmt(item.shiftHours()),
                    longFmt(item.activeLifeguardsNow()),
                    longFmt(item.activePostsCount()),
                    longFmt(item.activeRiskZonesCount()),
                    longFmt(item.occurrencesCount()) + " (" + item.severeOccurrencesCount() + ")",
                    longFmt(item.sosEscalatedOrUnackedCount()),
                    secondsFmt(item.avgSosAckSeconds())));
        }
        addTableOrEmpty(document,
                new float[]{2.0f, 1.7f, 0.8f, 0.8f, 0.9f, 0.8f, 0.7f, 0.8f, 1.1f, 0.9f, 0.9f},
                List.of("Praia", "Município", "Prior.", "Pressão", "Plantão", "Agora", "Postos",
                        "Risco", "Ocorr. (graves)", "SOS garg.", "ACK médio"),
                beaches,
                Set.of(3, 4, 5, 6, 7, 8, 9, 10));
    }

    private void renderHeatmap(
            Document document,
            AnalyticsReport report,
            AnalyticsReportSnapshot snapshot) throws DocumentException {
        section(document, "5. Mapa de calor agregado");
        var heat = snapshot.heatmap();
        List<List<String>> meta = List.of(
                List.of("Camada", heatmapLayerLabel(heat.layer())),
                List.of("Natureza", heat.nature() == null ? "Todas" : natureLabel(heat.nature())),
                List.of("Tamanho da célula", heat.cellMeters() + " m"),
                List.of("Eventos georreferenciados", longFmt(heat.totalEvents())),
                List.of("Pico por célula", longFmt(heat.maxCellCount())),
                List.of("Células com eventos", longFmt(heat.cells().size())));
        addTable(document, new float[]{4.5f, 3.5f}, List.of("Parâmetro", "Valor"), meta, Set.of(1));
        addNote(document, "Coordenadas apresentadas são centros de grade agregada (ST_SnapToGrid), "
                + "nunca posições individuais de cidadãos.");

        int maxCells = Math.max(10, properties.getReportPdfMaxHeatmapCells());
        int shown = Math.min(maxCells, heat.cells().size());
        if (heat.cells().size() > shown) {
            addNote(document, "Tabela limitada às " + shown + " células com maior contagem de "
                    + heat.cells().size() + "; as demais permanecem disponíveis na tela de analytics.");
        }
        List<List<String>> cells = new ArrayList<>();
        for (int i = 0; i < shown; i++) {
            HeatmapCell c = heat.cells().get(i);
            cells.add(List.of(
                    String.format(PT_BR, "%.5f", c.latitude()),
                    String.format(PT_BR, "%.5f", c.longitude()),
                    longFmt(c.count()),
                    numberFmt(c.weight()),
                    secondsFmt(c.avgResponseSeconds())));
        }
        addTableOrEmpty(document,
                new float[]{1.5f, 1.5f, 1.2f, 1.0f, 1.2f},
                List.of("Latitude", "Longitude", "Eventos", "Peso", "ACK médio"),
                cells,
                Set.of(2, 3, 4));
    }

    private void renderFlags(
            Document document,
            AnalyticsReportSnapshot snapshot,
            ZoneId zone) throws DocumentException {
        section(document, "6. Histórico de bandeiras e sinalização");
        var flags = snapshot.flagsHistory();
        Paragraph total = new Paragraph(
                "Horas totais rastreadas no período: " + hoursFmt(flags.totalTrackedHours()), BOLD);
        total.setSpacingAfter(6);
        document.add(total);

        List<List<String>> byFlag = new ArrayList<>();
        for (FlagColorDuration item : flags.byFlag()) {
            byFlag.add(List.of(
                    flagLabel(item.flag()),
                    longFmt(item.updatesCount()),
                    hoursFmt(item.hours()),
                    percentFmt(item.sharePercent())));
        }
        addTableOrEmpty(document,
                new float[]{2.4f, 1.4f, 1.4f, 1.4f},
                List.of("Bandeira", "Lançamentos", "Horas", "Participação"),
                byFlag,
                Set.of(1, 2, 3));

        subheading(document, "Cobertura e horas por praia");
        List<List<String>> byBeach = new ArrayList<>();
        for (BeachFlagSummary item : flags.byBeach()) {
            byBeach.add(List.of(
                    item.beachName(),
                    longFmt(item.updatesCount()),
                    hoursFmt(item.coveredHours()),
                    percentFmt(item.coveragePercent()),
                    hoursFmt(item.greenHours()),
                    hoursFmt(item.yellowHours()),
                    hoursFmt(item.redHours()),
                    hoursFmt(item.purpleHours()),
                    hoursFmt(item.blackHours())));
        }
        addTableOrEmpty(document,
                new float[]{2.1f, 0.9f, 0.9f, 1.0f, 0.9f, 0.9f, 0.9f, 0.9f, 0.9f},
                List.of("Praia", "Lanç.", "Horas", "Cobertura", "Verde", "Amarela", "Vermelha", "Roxa", "Preta"),
                byBeach,
                Set.of(1, 2, 3, 4, 5, 6, 7, 8));

        subheading(document, "Série diária de horas por bandeira");
        addSeriesNote(document, flags.dailySeries().size(), "Série diária");
        List<List<String>> daily = new ArrayList<>();
        for (FlagDailyPoint p : flags.dailySeries()) {
            daily.add(List.of(
                    DATE.format(p.day().atZone(zone)),
                    hoursFmt(p.greenHours()),
                    hoursFmt(p.yellowHours()),
                    hoursFmt(p.redHours()),
                    hoursFmt(p.purpleHours()),
                    hoursFmt(p.blackHours())));
        }
        addTableOrEmpty(document,
                new float[]{1.4f, 1.1f, 1.1f, 1.1f, 1.1f, 1.1f},
                List.of("Dia", "Verde", "Amarela", "Vermelha", "Roxa", "Preta"),
                limitRows(daily),
                Set.of(1, 2, 3, 4, 5));
    }

    private void renderOccupancy(
            Document document,
            AnalyticsReportSnapshot snapshot,
            ZoneId zone) throws DocumentException {
        section(document, "7. Curva histórica e perfil de lotação");
        var curve = snapshot.occupancyCurve();
        subheading(document, "Série temporal (" + curve.granularity().name() + ")");
        addSeriesNote(document, curve.series().size(), "Série de lotação");
        List<List<String>> series = new ArrayList<>();
        for (OccupancySeriesPoint p : curve.series()) {
            series.add(List.of(
                    DATE_TIME.format(p.bucket().atZone(zone)),
                    levelLabel(p.dominantLevel()),
                    numberFmt(p.avgScore()),
                    longFmt(p.totalSamples()),
                    longFmt(p.bucketsWithData())));
        }
        addTableOrEmpty(document,
                new float[]{1.9f, 1.5f, 1.0f, 1.1f, 1.2f},
                List.of("Intervalo", "Nível dominante", "Score médio", "Amostras", "Horas com dado"),
                limitRows(series),
                Set.of(2, 3, 4));

        subheading(document, "Perfil típico por hora do dia");
        List<List<String>> hours = new ArrayList<>();
        for (OccupancyHourProfile p : curve.byHourOfDay()) {
            hours.add(List.of(
                    String.format("%02d:00", p.hourOfDay()),
                    levelLabel(p.dominantLevel()),
                    numberFmt(p.avgScore()),
                    longFmt(p.observations())));
        }
        addTableOrEmpty(document,
                new float[]{1.2f, 1.8f, 1.2f, 1.4f},
                List.of("Hora", "Nível", "Score médio", "Observações"),
                hours,
                Set.of(2, 3));

        subheading(document, "Perfil típico por dia da semana");
        List<List<String>> weekdays = new ArrayList<>();
        for (OccupancyWeekdayProfile p : curve.byDayOfWeek()) {
            weekdays.add(List.of(
                    weekdayLabel(p.dayOfWeek()),
                    levelLabel(p.dominantLevel()),
                    numberFmt(p.avgScore()),
                    longFmt(p.observations())));
        }
        addTableOrEmpty(document,
                new float[]{1.6f, 1.8f, 1.2f, 1.4f},
                List.of("Dia da semana", "Nível", "Score médio", "Observações"),
                weekdays,
                Set.of(2, 3));
        addNote(document, "Amostras anônimas com k-anonimato mínimo configurado; níveis sem "
                + "amostras suficientes aparecem como 'Sem dados suficientes'.");
    }

    private void renderDailyRollup(
            Document document,
            AnalyticsReport report,
            AnalyticsReportSnapshot snapshot,
            ZoneId zone) throws DocumentException {
        section(document, "8. Consolidado diário (rollup horário materializado)");
        if (report.sectorId() != null) {
            addNote(document, "Consolidado materializado disponível apenas para relatórios sem "
                    + "filtro de setor; os números acima já contemplam o recorte.");
            return;
        }
        addNote(document, "Bloco lido da view materializada analytics_hourly_mv, atualizada "
                + "periodicamente; pode apresentar defasagem de poucos minutos frente às views ao vivo.");
        List<List<String>> rows = new ArrayList<>();
        for (DailyRollupPoint p : snapshot.dailyRollup()) {
            rows.add(List.of(
                    DATE.format(p.day().atZone(zone)),
                    longFmt(p.sosTotal()),
                    longFmt(p.sosAcked()),
                    longFmt(p.sosEscalated()),
                    longFmt(p.sosUnacked()),
                    longFmt(p.occurrencesTotal()),
                    longFmt(p.occurrencesSevere())));
        }
        addTableOrEmpty(document,
                new float[]{1.4f, 1.0f, 1.0f, 1.0f, 1.1f, 1.3f, 1.2f},
                List.of("Dia", "SOS", "Aceitos", "Escalonados", "Sem ACK", "Ocorrências", "Graves"),
                rows,
                Set.of(1, 2, 3, 4, 5, 6));
    }

    private void addCoverageSummaryTable(Document document, List<CoverageGapItem> items)
            throws DocumentException {
        List<List<String>> rows = new ArrayList<>();
        for (CoverageGapItem item : items) {
            rows.add(List.of(
                    item.beachName(),
                    priorityLabel(item.priorityLevel()),
                    numberFmt(item.pressureIndex()),
                    hoursFmt(item.shiftHours()),
                    longFmt(item.occurrencesCount()),
                    longFmt(item.sosEscalatedOrUnackedCount()),
                    secondsFmt(item.avgSosAckSeconds())));
        }
        addTableOrEmpty(document,
                new float[]{2.7f, 0.9f, 0.9f, 1.0f, 1.0f, 0.9f, 1.0f},
                List.of("Praia", "Prioridade", "Pressão", "Plantão", "Ocorr.", "SOS garg.", "ACK médio"),
                rows,
                Set.of(2, 3, 4, 5, 6));
    }

    private void addCategories(
            List<List<String>> rows,
            String dimension,
            List<CategoryCount> counts) {
        for (CategoryCount c : counts) {
            String label = switch (dimension) {
                case "Natureza" -> natureLabel(c.key());
                case "Desfecho" -> outcomeLabel(c.key());
                case "Origem" -> originLabel(c.key());
                default -> c.key();
            };
            rows.add(List.of(dimension, label, longFmt(c.count()), percentFmt(c.sharePercent())));
        }
    }

    private List<List<String>> limitRows(List<List<String>> rows) {
        int max = Math.max(20, properties.getReportPdfMaxSeriesPoints());
        if (rows.size() <= max) {
            return rows;
        }
        return new ArrayList<>(rows.subList(0, max));
    }

    private void addSeriesNote(Document document, int total, String label) throws DocumentException {
        int max = Math.max(20, properties.getReportPdfMaxSeriesPoints());
        if (total > max) {
            addNote(document, label + " com " + total + " pontos; exibindo os primeiros " + max
                    + " para manter o PDF compacto.");
        }
    }

    private void section(Document document, String title) throws DocumentException {
        Paragraph p = new Paragraph(title, SECTION);
        p.setSpacingBefore(14);
        p.setSpacingAfter(6);
        document.add(p);
    }

    private void subheading(Document document, String title) throws DocumentException {
        Paragraph p = new Paragraph(title, BOLD);
        p.setSpacingBefore(8);
        p.setSpacingAfter(4);
        document.add(p);
    }

    private void addNote(Document document, String text) throws DocumentException {
        Paragraph p = new Paragraph(text, SMALL);
        p.setSpacingBefore(3);
        p.setSpacingAfter(6);
        document.add(p);
    }

    private void addTableOrEmpty(
            Document document,
            float[] widths,
            List<String> headers,
            List<List<String>> rows,
            Set<Integer> rightColumns) throws DocumentException {
        if (rows.isEmpty()) {
            addNote(document, "Sem dados no período para este bloco.");
            return;
        }
        addTable(document, widths, headers, rows, rightColumns);
    }

    private void addTable(
            Document document,
            float[] widths,
            List<String> headers,
            List<List<String>> rows,
            Set<Integer> rightColumns) throws DocumentException {
        PdfPTable table = new PdfPTable(widths.length);
        table.setWidthPercentage(100);
        table.setWidths(widths);
        table.setHeaderRows(1);
        table.setSplitLate(false);
        table.setSpacingBefore(2);
        table.setSpacingAfter(6);

        for (int i = 0; i < headers.size(); i++) {
            table.addCell(cell(headers.get(i), HEADER_CELL, OCEAN, rightColumns.contains(i)));
        }
        int rowIndex = 0;
        for (List<String> row : rows) {
            RGBColor background = rowIndex % 2 == 0 ? new RGBColor(255, 255, 255) : OCEAN_LIGHT;
            for (int i = 0; i < row.size(); i++) {
                table.addCell(cell(row.get(i), BODY, background, rightColumns.contains(i)));
            }
            rowIndex++;
        }
        document.add(table);
    }

    private PdfPCell cell(String text, Font font, RGBColor background, boolean rightAligned) {
        PdfPCell cell = new PdfPCell(new Phrase(text == null ? "" : text, font));
        cell.setBackgroundColor(background);
        cell.setBorderColor(BORDER);
        cell.setPadding(4f);
        cell.setVerticalAlignment(Element.ALIGN_MIDDLE);
        cell.setHorizontalAlignment(rightAligned ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
        return cell;
    }

    private static DecimalFormat decimalFormat() {
        DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(PT_BR);
        DecimalFormat format = new DecimalFormat("#,##0.00", symbols);
        format.setMinimumFractionDigits(0);
        format.setMaximumFractionDigits(2);
        return format;
    }

    private static String longFmt(long value) {
        return String.format(PT_BR, "%,d", value);
    }

    private static String numberFmt(double value) {
        return decimalFormat().format(value);
    }

    private static String hoursFmt(double hours) {
        return decimalFormat().format(hours) + " h";
    }

    private static String percentFmt(double percent) {
        return decimalFormat().format(percent) + "%";
    }

    private static String secondsFmt(Double seconds) {
        if (seconds == null) {
            return "—";
        }
        if (seconds < 60.0) {
            return String.format(PT_BR, "%.0f s", seconds);
        }
        long mins = (long) Math.floor(seconds / 60.0);
        long rem = Math.round(seconds % 60.0);
        return rem > 0 ? mins + "m " + rem + "s" : mins + "m";
    }

    private static String nullToDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    private static String heatmapLayerLabel(HeatmapLayer layer) {
        return switch (layer) {
            case OCCURRENCES -> "Ocorrências";
            case SOS_CALLS -> "Chamados SOS";
            case SOS_GAPS -> "Gargalos de SOS";
            case UNMAPPED_SIGNALS -> "Áreas não mapeadas";
            case RISK_ZONES -> "Zonas de risco";
        };
    }

    private static String natureLabel(String key) {
        if (key == null) {
            return "—";
        }
        return switch (key) {
            case "RESCUE" -> "Salvamento";
            case "FIRST_AID" -> "Primeiros socorros";
            case "DROWNING" -> "Afogamento";
            case "MISSING_PERSON" -> "Desaparecido";
            case "MARINE_ANIMAL" -> "Animal marinho";
            case "OTHER" -> "Outros";
            default -> key;
        };
    }

    private static String outcomeLabel(String key) {
        if (key == null) {
            return "—";
        }
        return switch (key) {
            case "RESOLVED" -> "Resolvida no local";
            case "REFERRED" -> "Encaminhada à saúde";
            case "FALSE_ALARM" -> "Alarme falso";
            case "CANCELLED" -> "Cancelada";
            case "PENDING" -> "Em aberto";
            default -> key;
        };
    }

    private static String originLabel(String key) {
        if (key == null) {
            return "—";
        }
        return switch (key) {
            case "SOS_CITIZEN" -> "SOS Cidadão";
            case "CBM_193" -> "Central 193";
            case "FIELD_ATTENDED" -> "Atendimento em campo";
            case "EXTERNAL_OTHER" -> "Outro canal";
            default -> key;
        };
    }

    private static String priorityLabel(String key) {
        if (key == null) {
            return "—";
        }
        return switch (key) {
            case "CRITICAL" -> "Crítica";
            case "HIGH" -> "Alta";
            case "MODERATE" -> "Moderada";
            case "LOW" -> "Baixa";
            default -> key;
        };
    }

    private static String flagLabel(String key) {
        if (key == null) {
            return "—";
        }
        return switch (key) {
            case "GREEN" -> "Verde";
            case "YELLOW" -> "Amarela";
            case "RED" -> "Vermelha";
            case "PURPLE" -> "Roxa";
            case "BLACK" -> "Preta";
            default -> key;
        };
    }

    private static String levelLabel(String key) {
        if (key == null) {
            return "—";
        }
        return switch (key) {
            case "INSUFFICIENT_DATA" -> "Sem dados suficientes";
            case "LOW" -> "Baixa";
            case "MODERATE" -> "Moderada";
            case "HIGH" -> "Alta";
            case "EXTREME" -> "Lotada";
            default -> key;
        };
    }

    private static String weekdayLabel(int dow) {
        return switch (dow) {
            case 0 -> "Domingo";
            case 1 -> "Segunda-feira";
            case 2 -> "Terça-feira";
            case 3 -> "Quarta-feira";
            case 4 -> "Quinta-feira";
            case 5 -> "Sexta-feira";
            case 6 -> "Sábado";
            default -> String.valueOf(dow);
        };
    }

    /** Cabeçalho e rodapé com escopo, identificador do relatório e paginação. */
    private static final class ReportPageEvent extends PdfPageEventHelper {

        private final AnalyticsReport report;
        private final ZoneId zone;

        private ReportPageEvent(AnalyticsReport report, ZoneId zone) {
            this.report = report;
            this.zone = zone;
        }

        @Override
        public void onEndPage(PdfWriter writer, Document document) {
            PdfContentByte cb = writer.getDirectContent();
            float width = document.getPageSize().getWidth();
            float height = document.getPageSize().getHeight();
            try {
                BaseFont base = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, BaseFont.NOT_EMBEDDED);

                cb.setColorStroke(BORDER);
                cb.setLineWidth(0.5f);
                cb.moveTo(34, height - 38);
                cb.lineTo(width - 34, height - 38);
                cb.stroke();
                cb.setColorFill(MUTED);
                cb.beginText();
                cb.setFontAndSize(base, 7.5f);
                cb.showTextAligned(Element.ALIGN_LEFT,
                        "MarAberto · Relatório operacional · " + truncate(report.scopeLabel(), 70),
                        34, height - 32, 0);
                cb.showTextAligned(Element.ALIGN_RIGHT,
                        DATE_TIME.format(report.createdAt().atZone(zone)),
                        width - 34, height - 32, 0);
                cb.endText();

                cb.setColorStroke(BORDER);
                cb.moveTo(34, 32);
                cb.lineTo(width - 34, 32);
                cb.stroke();
                cb.setColorFill(MUTED);
                cb.beginText();
                cb.setFontAndSize(base, 7.5f);
                cb.showTextAligned(Element.ALIGN_LEFT,
                        "Documento gerado automaticamente · sem dados pessoais (LGPD) · ID "
                                + report.id(),
                        34, 22, 0);
                cb.showTextAligned(Element.ALIGN_RIGHT,
                        "Página " + writer.getPageNumber(),
                        width - 34, 22, 0);
                cb.endText();
            } catch (DocumentException | java.io.IOException ex) {
                throw new IllegalStateException("Falha ao desenhar cabeçalho/rodapé do PDF", ex);
            }
        }

        private static String truncate(String value, int max) {
            if (value == null) {
                return "";
            }
            return value.length() <= max ? value : value.substring(0, max - 1) + "…";
        }
    }
}
