package com.maraberto.analytics.api;

import com.maraberto.analytics.domain.HeatmapLayer;
import com.maraberto.analytics.domain.TimeGranularity;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Contratos de resposta das consultas analíticas da coordenação
 * ({@code /api/v1/management/analytics/**}).
 *
 * <p>Nenhum contrato expõe PII, matrícula/nome de operadores ou coordenadas
 * individuais de vítimas ou banhistas (RF16 / ADR-012 / RNF15).
 */
public final class AnalyticsViews {

    private AnalyticsViews() {
    }

    @Schema(description = "Janela temporal efetivamente aplicada na consulta")
    public record Period(
            Instant from,
            Instant to,
            String timezone,
            UUID beachId,
            UUID sectorId) {
    }

    @Schema(description = "Resumo executivo do período para a central de coordenação")
    public record OverviewView(
            Period period,
            long totalSosCalls,
            long ackedSosCalls,
            long unackedSosCalls,
            long escalatedSosCalls,
            Double avgSosAckSeconds,
            Double p90SosAckSeconds,
            long totalOccurrences,
            long severeOccurrences,
            long ciospPendingOccurrences,
            double totalShiftHours,
            long activeLifeguardsNow,
            long unmappedSignalsCount,
            long activeRiskZonesCount,
            List<CoverageGapItem> topPressureBeaches,
            List<SectorHotspot> topSectorHotspots,
            List<FlagHotspot> topFlagHotspots) {
    }

    public record SectorHotspot(
            UUID beachId,
            String beachName,
            UUID sectorId,
            String sectorName,
            long occurrencesCount,
            long severeCount,
            long sosOriginCount) {
    }

    public record FlagHotspot(
            UUID beachId,
            String beachName,
            long updatesCount,
            double highRiskHours,
            double totalHours) {
    }

    @Schema(description = "Métricas consolidadas de tempo de resposta do SOS")
    public record SosResponseView(
            Period period,
            TimeGranularity granularity,
            SosResponseSummary summary,
            List<SosResponseByBeach> byBeach,
            List<SosResponsePoint> series) {
    }

    public record SosResponseSummary(
            long totalCalls,
            long ackedCalls,
            long resolvedCalls,
            long unackedCalls,
            long escalatedCalls,
            double ackRatePercent,
            double escalationRatePercent,
            Double avgAckSeconds,
            Double p50AckSeconds,
            Double p90AckSeconds,
            Double p95AckSeconds,
            Double avgResolutionSeconds,
            Double avgTotalSeconds) {
    }

    public record SosResponseByBeach(
            UUID beachId,
            String beachName,
            long totalCalls,
            long ackedCalls,
            long unackedCalls,
            long escalatedCalls,
            Double avgAckSeconds,
            Double p90AckSeconds) {
    }

    public record SosResponsePoint(
            Instant bucket,
            long totalCalls,
            long ackedCalls,
            long escalatedCalls,
            Double avgAckSeconds,
            Double p90AckSeconds) {
    }

    @Schema(description = "Distribuição e evolução temporal de ocorrências")
    public record OccurrencesAnalyticsView(
            Period period,
            TimeGranularity granularity,
            long total,
            long openCount,
            long ciospPendingCount,
            List<CategoryCount> byNature,
            List<CategoryCount> byOutcome,
            List<CategoryCount> byOrigin,
            List<BeachOccurrenceCount> byBeach,
            List<OccurrenceSeriesPoint> series) {
    }

    public record CategoryCount(
            String key,
            long count,
            double sharePercent) {
    }

    public record BeachOccurrenceCount(
            UUID beachId,
            String beachName,
            UUID sectorId,
            String sectorName,
            long total,
            long severeCount,
            long sosOriginCount,
            long ciospPendingCount) {
    }

    public record OccurrenceSeriesPoint(
            Instant bucket,
            long total,
            long severeCount,
            long sosOriginCount) {
    }

    @Schema(description = "Cruzamento de demanda vs. cobertura de guarda-vidas por área de banho")
    public record CoverageGapsView(
            Period period,
            double totalShiftHours,
            long totalOccurrences,
            long totalUnackedOrEscalatedSos,
            List<CoverageGapItem> beaches) {
    }

    public record CoverageGapItem(
            UUID beachId,
            String beachName,
            String municipality,
            int activePostsCount,
            int activeRiskZonesCount,
            int permanentRiskZonesCount,
            long activeLifeguardsNow,
            double shiftHours,
            double avgConcurrentLifeguards,
            long occurrencesCount,
            long severeOccurrencesCount,
            long sosTotalCount,
            long sosEscalatedOrUnackedCount,
            Double avgSosAckSeconds,
            Double occurrencesPer100ShiftHours,
            double pressureIndex,
            String priorityLevel) {
    }

    @Schema(description = "Mapa de calor em grade agregada (RF16 — sem coordenadas individuais)")
    public record HeatmapView(
            Period period,
            HeatmapLayer layer,
            String nature,
            int cellMeters,
            long totalEvents,
            long maxCellCount,
            List<HeatmapCell> cells) {
    }

    public record HeatmapCell(
            double latitude,
            double longitude,
            long count,
            double weight,
            Double avgResponseSeconds) {
    }

    @Schema(description = "Histórico de sinalizações por bandeira e lacunas de cobertura")
    public record FlagsHistoryView(
            Period period,
            double totalTrackedHours,
            List<FlagColorDuration> byFlag,
            List<BeachFlagSummary> byBeach,
            List<FlagDailyPoint> dailySeries) {
    }

    public record FlagColorDuration(
            String flag,
            long updatesCount,
            double hours,
            double sharePercent) {
    }

    public record BeachFlagSummary(
            UUID beachId,
            String beachName,
            long updatesCount,
            double coveredHours,
            double coveragePercent,
            double greenHours,
            double yellowHours,
            double redHours,
            double purpleHours,
            double blackHours) {
    }

    public record FlagDailyPoint(
            Instant day,
            double greenHours,
            double yellowHours,
            double redHours,
            double purpleHours,
            double blackHours) {
    }

    @Schema(description = "Curva histórica e perfil típico de lotação (rollup anônimo)")
    public record OccupancyCurveView(
            Period period,
            TimeGranularity granularity,
            List<OccupancySeriesPoint> series,
            List<OccupancyHourProfile> byHourOfDay,
            List<OccupancyWeekdayProfile> byDayOfWeek) {
    }

    public record OccupancySeriesPoint(
            Instant bucket,
            double avgScore,
            String dominantLevel,
            long totalSamples,
            long bucketsWithData) {
    }

    public record OccupancyHourProfile(
            int hourOfDay,
            double avgScore,
            String dominantLevel,
            long observations) {
    }

    public record OccupancyWeekdayProfile(
            int dayOfWeek,
            double avgScore,
            String dominantLevel,
            long observations) {
    }

    @Schema(description = "Consolidado diário vindo do rollup horário materializado (relatórios PDF)")
    public record DailyRollupPoint(
            Instant day,
            long sosTotal,
            long sosAcked,
            long sosEscalated,
            long sosUnacked,
            long occurrencesTotal,
            long occurrencesSevere) {
    }
}
