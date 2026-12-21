package com.maraberto.analytics.application;

import com.maraberto.analytics.api.AnalyticsViews.BeachFlagSummary;
import com.maraberto.analytics.api.AnalyticsViews.BeachOccurrenceCount;
import com.maraberto.analytics.api.AnalyticsViews.CategoryCount;
import com.maraberto.analytics.api.AnalyticsViews.CoverageGapItem;
import com.maraberto.analytics.api.AnalyticsViews.CoverageGapsView;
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
import com.maraberto.analytics.domain.AnalyticsFilter;
import com.maraberto.analytics.domain.HeatmapLayer;
import com.maraberto.analytics.domain.InvalidAnalyticsQueryException;
import com.maraberto.analytics.domain.TimeGranularity;
import com.maraberto.analytics.infra.AnalyticsQueryRepository;
import com.maraberto.analytics.infra.AnalyticsQueryRepository.OccurrenceTotals;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Orquestra validações de consulta e agregações operacionais da coordenação.
 */
@Service
public class AnalyticsService {

    private static final Set<String> VALID_NATURES = Set.of(
            "RESCUE", "FIRST_AID", "DROWNING", "MISSING_PERSON", "MARINE_ANIMAL", "OTHER");

    private static final int TOP_PRESSURE_LIMIT = 5;

    private final AnalyticsQueryRepository repository;
    private final AnalyticsProperties properties;
    private final Duration leaseTimeout;

    public AnalyticsService(
            AnalyticsQueryRepository repository,
            AnalyticsProperties properties,
            @Value("${maraberto.dispatch.shift-idle-timeout:PT15M}") Duration leaseTimeout) {
        this.repository = repository;
        this.properties = properties;
        this.leaseTimeout = leaseTimeout;
    }

    public AnalyticsFilter resolveFilter(
            Instant from,
            Instant to,
            UUID beachId,
            UUID sectorId,
            String timezone,
            UUID requesterId,
            boolean unrestricted) {
        Instant effectiveTo = to != null ? to : Instant.now();
        Instant effectiveFrom = from != null
                ? from
                : effectiveTo.minus(properties.getDefaultRangeDays(), ChronoUnit.DAYS);

        if (!effectiveFrom.isBefore(effectiveTo)) {
            throw new InvalidAnalyticsQueryException(
                    "O parâmetro 'from' deve ser anterior a 'to'.");
        }
        long rangeDays = Duration.between(effectiveFrom, effectiveTo).toDays();
        if (rangeDays > properties.getMaxRangeDays()) {
            throw new InvalidAnalyticsQueryException(
                    "O intervalo máximo permitido é de " + properties.getMaxRangeDays() + " dias.");
        }

        ZoneId zone = parseZone(timezone);
        return new AnalyticsFilter(
                effectiveFrom,
                effectiveTo,
                beachId,
                sectorId,
                zone,
                requesterId,
                unrestricted);
    }

    @Transactional(readOnly = true)
    public OverviewView overview(AnalyticsFilter filter) {
        SosResponseSummary sos = repository.querySosSummary(filter);
        OccurrenceTotals occ = repository.queryOccurrenceTotals(filter);
        List<CoverageGapItem> gaps = repository.queryCoverageGaps(filter, leaseTimeout.toSeconds());
        long unmapped = repository.countUnmappedSignals(filter);

        double totalShiftHours = round2(gaps.stream().mapToDouble(CoverageGapItem::shiftHours).sum());
        long activeNow = gaps.stream().mapToLong(CoverageGapItem::activeLifeguardsNow).sum();
        long activeRiskZones = gaps.stream().mapToLong(CoverageGapItem::activeRiskZonesCount).sum();
        List<CoverageGapItem> topPressure = gaps.stream()
                .filter(g -> g.pressureIndex() > 0.0 || g.occurrencesCount() > 0 || g.sosTotalCount() > 0)
                .limit(TOP_PRESSURE_LIMIT)
                .toList();
        List<SectorHotspot> topSectors = repository.queryTopSectorHotspots(filter, TOP_PRESSURE_LIMIT);
        List<FlagHotspot> topFlags = repository.queryTopFlagHotspots(filter, TOP_PRESSURE_LIMIT);

        return new OverviewView(
                toPeriod(filter),
                sos.totalCalls(),
                sos.ackedCalls(),
                sos.unackedCalls(),
                sos.escalatedCalls(),
                sos.avgAckSeconds(),
                sos.p90AckSeconds(),
                occ.total(),
                occ.severeCount(),
                occ.ciospPendingCount(),
                totalShiftHours,
                activeNow,
                unmapped,
                activeRiskZones,
                topPressure,
                topSectors,
                topFlags);
    }

    @Transactional(readOnly = true)
    public SosResponseView sosResponse(AnalyticsFilter filter, TimeGranularity granularity) {
        TimeGranularity effectiveGranularity = effectiveGranularity(filter, granularity);
        SosResponseSummary summary = repository.querySosSummary(filter);
        List<SosResponseByBeach> byBeach = repository.querySosByBeach(filter);
        List<SosResponsePoint> series = repository.querySosSeries(filter, effectiveGranularity);
        return new SosResponseView(toPeriod(filter), effectiveGranularity, summary, byBeach, series);
    }

    @Transactional(readOnly = true)
    public OccurrencesAnalyticsView occurrences(AnalyticsFilter filter, TimeGranularity granularity) {
        TimeGranularity effectiveGranularity = effectiveGranularity(filter, granularity);
        OccurrenceTotals totals = repository.queryOccurrenceTotals(filter);
        List<CategoryCount> byNature = repository.queryOccurrenceByCategory(filter, "nature", totals.total());
        List<CategoryCount> byOutcome = repository.queryOccurrenceByCategory(filter, "outcome_type", totals.total());
        List<CategoryCount> byOrigin = repository.queryOccurrenceByCategory(filter, "origin", totals.total());
        List<BeachOccurrenceCount> byBeach = repository.queryOccurrencesByBeach(filter);
        List<OccurrenceSeriesPoint> series = repository.queryOccurrenceSeries(filter, effectiveGranularity);
        return new OccurrencesAnalyticsView(
                toPeriod(filter),
                effectiveGranularity,
                totals.total(),
                totals.openCount(),
                totals.ciospPendingCount(),
                byNature,
                byOutcome,
                byOrigin,
                byBeach,
                series);
    }

    @Transactional(readOnly = true)
    public CoverageGapsView coverageGaps(AnalyticsFilter filter) {
        List<CoverageGapItem> beaches = repository.queryCoverageGaps(filter, leaseTimeout.toSeconds());
        double totalShiftHours = round2(beaches.stream().mapToDouble(CoverageGapItem::shiftHours).sum());
        long totalOccurrences = beaches.stream().mapToLong(CoverageGapItem::occurrencesCount).sum();
        long totalSosGaps = beaches.stream().mapToLong(CoverageGapItem::sosEscalatedOrUnackedCount).sum();
        return new CoverageGapsView(
                toPeriod(filter),
                totalShiftHours,
                totalOccurrences,
                totalSosGaps,
                beaches);
    }

    @Transactional(readOnly = true)
    public HeatmapView heatmap(
            AnalyticsFilter filter,
            HeatmapLayer layer,
            String nature,
            Integer cellMeters) {
        HeatmapLayer effectiveLayer = resolveLayer(layer);
        String normalizedNature = normalizeNature(nature);
        int effectiveCell = resolveCellMeters(cellMeters);

        List<HeatmapCell> cells = repository.queryHeatmap(
                filter,
                effectiveLayer,
                normalizedNature,
                effectiveCell,
                properties.getHeatmapMaxCells());
        long totalEvents = cells.stream().mapToLong(HeatmapCell::count).sum();
        long maxCount = cells.stream().mapToLong(HeatmapCell::count).max().orElse(0L);
        return new HeatmapView(
                toPeriod(filter),
                effectiveLayer,
                normalizedNature,
                effectiveCell,
                totalEvents,
                maxCount,
                cells);
    }

    @Transactional(readOnly = true)
    public FlagsHistoryView flagsHistory(AnalyticsFilter filter) {
        List<FlagColorDuration> byFlag = repository.queryFlagsByColor(filter);
        List<BeachFlagSummary> byBeach = repository.queryFlagsByBeach(filter);
        List<FlagDailyPoint> daily = repository.queryFlagsDailySeries(filter);
        double totalHours = round2(byFlag.stream().mapToDouble(FlagColorDuration::hours).sum());
        return new FlagsHistoryView(toPeriod(filter), totalHours, byFlag, byBeach, daily);
    }

    @Transactional(readOnly = true)
    public OccupancyCurveView occupancyCurve(AnalyticsFilter filter, TimeGranularity granularity) {
        TimeGranularity effectiveGranularity = effectiveGranularity(filter, granularity);
        List<OccupancySeriesPoint> series = repository.queryOccupancySeries(filter, effectiveGranularity);
        List<OccupancyHourProfile> byHour = repository.queryOccupancyByHourOfDay(filter);
        List<OccupancyWeekdayProfile> byDay = repository.queryOccupancyByDayOfWeek(filter);
        return new OccupancyCurveView(toPeriod(filter), effectiveGranularity, series, byHour, byDay);
    }

    private ZoneId parseZone(String timezone) {
        String raw = (timezone == null || timezone.isBlank())
                ? properties.getDefaultTimezone()
                : timezone.trim();
        try {
            return ZoneId.of(raw);
        } catch (DateTimeException ex) {
            throw new InvalidAnalyticsQueryException("Fuso horário inválido: " + raw);
        }
    }

    public TimeGranularity effectiveGranularity(AnalyticsFilter filter, TimeGranularity requested) {
        if (requested != null) {
            return requested;
        }
        long hours = Duration.between(filter.from(), filter.to()).toHours();
        if (hours <= 72) {
            return TimeGranularity.HOUR;
        }
        if (hours <= 24L * 90) {
            return TimeGranularity.DAY;
        }
        return TimeGranularity.WEEK;
    }

    public int resolveCellMeters(Integer requested) {
        int value = requested != null ? requested : properties.getHeatmapDefaultCellMeters();
        if (value < properties.getHeatmapMinCellMeters() || value > properties.getHeatmapMaxCellMeters()) {
            throw new InvalidAnalyticsQueryException(
                    "O parâmetro 'cellMeters' deve estar entre "
                            + properties.getHeatmapMinCellMeters()
                            + " e "
                            + properties.getHeatmapMaxCellMeters()
                            + " metros.");
        }
        return value;
    }

    public HeatmapLayer resolveLayer(HeatmapLayer requested) {
        return requested != null ? requested : HeatmapLayer.OCCURRENCES;
    }

    public String normalizeNature(String nature) {
        if (nature == null || nature.isBlank()) {
            return null;
        }
        String upper = nature.trim().toUpperCase();
        if (!VALID_NATURES.contains(upper)) {
            throw new InvalidAnalyticsQueryException("Natureza de ocorrência inválida: " + nature);
        }
        return upper;
    }

    private static Period toPeriod(AnalyticsFilter filter) {
        return new Period(
                filter.from(),
                filter.to(),
                filter.timezoneId(),
                filter.beachId(),
                filter.sectorId());
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
