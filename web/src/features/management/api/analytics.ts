import { apiRequest } from "@/shared/lib/api-client";

export type TimeGranularity = "HOUR" | "DAY" | "WEEK";
export type HeatmapLayer =
  | "OCCURRENCES"
  | "SOS_CALLS"
  | "SOS_GAPS"
  | "UNMAPPED_SIGNALS"
  | "RISK_ZONES";

export interface AnalyticsPeriod {
  readonly from: string;
  readonly to: string;
  readonly timezone: string;
  readonly beachId: string | null;
  readonly sectorId: string | null;
}

export interface CoverageGapItem {
  readonly beachId: string;
  readonly beachName: string;
  readonly municipality: string;
  readonly activePostsCount: number;
  readonly activeRiskZonesCount: number;
  readonly permanentRiskZonesCount: number;
  readonly activeLifeguardsNow: number;
  readonly shiftHours: number;
  readonly avgConcurrentLifeguards: number;
  readonly occurrencesCount: number;
  readonly severeOccurrencesCount: number;
  readonly sosTotalCount: number;
  readonly sosEscalatedOrUnackedCount: number;
  readonly avgSosAckSeconds: number | null;
  readonly occurrencesPer100ShiftHours: number | null;
  readonly pressureIndex: number;
  readonly priorityLevel: "CRITICAL" | "HIGH" | "MODERATE" | "LOW" | string;
}

export interface SectorHotspot {
  readonly beachId: string | null;
  readonly beachName: string;
  readonly sectorId: string | null;
  readonly sectorName: string;
  readonly occurrencesCount: number;
  readonly severeCount: number;
  readonly sosOriginCount: number;
}

export interface FlagHotspot {
  readonly beachId: string;
  readonly beachName: string;
  readonly updatesCount: number;
  readonly highRiskHours: number;
  readonly totalHours: number;
}

export interface AnalyticsOverview {
  readonly period: AnalyticsPeriod;
  readonly totalSosCalls: number;
  readonly ackedSosCalls: number;
  readonly unackedSosCalls: number;
  readonly escalatedSosCalls: number;
  readonly avgSosAckSeconds: number | null;
  readonly p90SosAckSeconds: number | null;
  readonly totalOccurrences: number;
  readonly severeOccurrences: number;
  readonly ciospPendingOccurrences: number;
  readonly totalShiftHours: number;
  readonly activeLifeguardsNow: number;
  readonly unmappedSignalsCount: number;
  readonly activeRiskZonesCount: number;
  readonly topPressureBeaches: readonly CoverageGapItem[];
  readonly topSectorHotspots: readonly SectorHotspot[];
  readonly topFlagHotspots: readonly FlagHotspot[];
}

export interface SosResponseSummary {
  readonly totalCalls: number;
  readonly ackedCalls: number;
  readonly resolvedCalls: number;
  readonly unackedCalls: number;
  readonly escalatedCalls: number;
  readonly ackRatePercent: number;
  readonly escalationRatePercent: number;
  readonly avgAckSeconds: number | null;
  readonly p50AckSeconds: number | null;
  readonly p90AckSeconds: number | null;
  readonly p95AckSeconds: number | null;
  readonly avgResolutionSeconds: number | null;
  readonly avgTotalSeconds: number | null;
}

export interface SosResponseByBeach {
  readonly beachId: string | null;
  readonly beachName: string;
  readonly totalCalls: number;
  readonly ackedCalls: number;
  readonly unackedCalls: number;
  readonly escalatedCalls: number;
  readonly avgAckSeconds: number | null;
  readonly p90AckSeconds: number | null;
}

export interface SosResponsePoint {
  readonly bucket: string;
  readonly totalCalls: number;
  readonly ackedCalls: number;
  readonly escalatedCalls: number;
  readonly avgAckSeconds: number | null;
  readonly p90AckSeconds: number | null;
}

export interface SosResponseAnalytics {
  readonly period: AnalyticsPeriod;
  readonly granularity: TimeGranularity;
  readonly summary: SosResponseSummary;
  readonly byBeach: readonly SosResponseByBeach[];
  readonly series: readonly SosResponsePoint[];
}

export interface CategoryCount {
  readonly key: string;
  readonly count: number;
  readonly sharePercent: number;
}

export interface BeachOccurrenceCount {
  readonly beachId: string | null;
  readonly beachName: string;
  readonly sectorId: string | null;
  readonly sectorName: string | null;
  readonly total: number;
  readonly severeCount: number;
  readonly sosOriginCount: number;
  readonly ciospPendingCount: number;
}

export interface OccurrenceSeriesPoint {
  readonly bucket: string;
  readonly total: number;
  readonly severeCount: number;
  readonly sosOriginCount: number;
}

export interface OccurrencesAnalytics {
  readonly period: AnalyticsPeriod;
  readonly granularity: TimeGranularity;
  readonly total: number;
  readonly openCount: number;
  readonly ciospPendingCount: number;
  readonly byNature: readonly CategoryCount[];
  readonly byOutcome: readonly CategoryCount[];
  readonly byOrigin: readonly CategoryCount[];
  readonly byBeach: readonly BeachOccurrenceCount[];
  readonly series: readonly OccurrenceSeriesPoint[];
}

export interface CoverageGapsAnalytics {
  readonly period: AnalyticsPeriod;
  readonly totalShiftHours: number;
  readonly totalOccurrences: number;
  readonly totalUnackedOrEscalatedSos: number;
  readonly beaches: readonly CoverageGapItem[];
}

export interface HeatmapCell {
  readonly latitude: number;
  readonly longitude: number;
  readonly count: number;
  readonly weight: number;
  readonly avgResponseSeconds: number | null;
}

export interface HeatmapAnalytics {
  readonly period: AnalyticsPeriod;
  readonly layer: HeatmapLayer;
  readonly nature: string | null;
  readonly cellMeters: number;
  readonly totalEvents: number;
  readonly maxCellCount: number;
  readonly cells: readonly HeatmapCell[];
}

export interface FlagColorDuration {
  readonly flag: string;
  readonly updatesCount: number;
  readonly hours: number;
  readonly sharePercent: number;
}

export interface BeachFlagSummary {
  readonly beachId: string;
  readonly beachName: string;
  readonly updatesCount: number;
  readonly coveredHours: number;
  readonly coveragePercent: number;
  readonly greenHours: number;
  readonly yellowHours: number;
  readonly redHours: number;
  readonly purpleHours: number;
  readonly blackHours: number;
}

export interface FlagDailyPoint {
  readonly day: string;
  readonly greenHours: number;
  readonly yellowHours: number;
  readonly redHours: number;
  readonly purpleHours: number;
  readonly blackHours: number;
}

export interface FlagsHistoryAnalytics {
  readonly period: AnalyticsPeriod;
  readonly totalTrackedHours: number;
  readonly byFlag: readonly FlagColorDuration[];
  readonly byBeach: readonly BeachFlagSummary[];
  readonly dailySeries: readonly FlagDailyPoint[];
}

export interface OccupancySeriesPoint {
  readonly bucket: string;
  readonly avgScore: number;
  readonly dominantLevel: string;
  readonly totalSamples: number;
  readonly bucketsWithData: number;
}

export interface OccupancyHourProfile {
  readonly hourOfDay: number;
  readonly avgScore: number;
  readonly dominantLevel: string;
  readonly observations: number;
}

export interface OccupancyWeekdayProfile {
  readonly dayOfWeek: number;
  readonly avgScore: number;
  readonly dominantLevel: string;
  readonly observations: number;
}

export interface OccupancyCurveAnalytics {
  readonly period: AnalyticsPeriod;
  readonly granularity: TimeGranularity;
  readonly series: readonly OccupancySeriesPoint[];
  readonly byHourOfDay: readonly OccupancyHourProfile[];
  readonly byDayOfWeek: readonly OccupancyWeekdayProfile[];
}

export interface AnalyticsQueryParams {
  readonly from: string;
  readonly to: string;
  readonly beachId?: string;
  readonly sectorId?: string;
  readonly tz?: string;
  readonly granularity?: TimeGranularity;
}

function buildQuery(
  params: AnalyticsQueryParams,
  extra?: Record<string, string | number | undefined>,
): string {
  const qs = new URLSearchParams();
  qs.set("from", params.from);
  qs.set("to", params.to);
  if (params.beachId) qs.set("beachId", params.beachId);
  if (params.sectorId) qs.set("sectorId", params.sectorId);
  if (params.tz) qs.set("tz", params.tz);
  if (params.granularity) qs.set("granularity", params.granularity);
  if (extra) {
    for (const [k, v] of Object.entries(extra)) {
      if (v !== undefined && v !== "") {
        qs.set(k, String(v));
      }
    }
  }
  return `?${qs.toString()}`;
}

export function fetchAnalyticsOverview(
  params: AnalyticsQueryParams,
): Promise<AnalyticsOverview> {
  return apiRequest<AnalyticsOverview>(
    `/api/v1/management/analytics/overview${buildQuery(params)}`,
    {},
  );
}

export function fetchSosResponse(
  params: AnalyticsQueryParams,
): Promise<SosResponseAnalytics> {
  return apiRequest<SosResponseAnalytics>(
    `/api/v1/management/analytics/sos-response${buildQuery(params)}`,
    {},
  );
}

export function fetchOccurrencesAnalytics(
  params: AnalyticsQueryParams,
): Promise<OccurrencesAnalytics> {
  return apiRequest<OccurrencesAnalytics>(
    `/api/v1/management/analytics/occurrences${buildQuery(params)}`,
    {},
  );
}

export function fetchCoverageGaps(
  params: AnalyticsQueryParams,
): Promise<CoverageGapsAnalytics> {
  return apiRequest<CoverageGapsAnalytics>(
    `/api/v1/management/analytics/coverage-gaps${buildQuery(params)}`,
    {},
  );
}

export function fetchHeatmap(
  params: AnalyticsQueryParams,
  options: {
    readonly layer: HeatmapLayer;
    readonly nature?: string;
    readonly cellMeters?: number;
  },
): Promise<HeatmapAnalytics> {
  return apiRequest<HeatmapAnalytics>(
    `/api/v1/management/analytics/heatmap${buildQuery(params, {
      layer: options.layer,
      nature: options.nature,
      cellMeters: options.cellMeters,
    })}`,
    {},
  );
}

export function fetchFlagsHistory(
  params: AnalyticsQueryParams,
): Promise<FlagsHistoryAnalytics> {
  return apiRequest<FlagsHistoryAnalytics>(
    `/api/v1/management/analytics/flags-history${buildQuery(params)}`,
    {},
  );
}

export function fetchOccupancyCurve(
  params: AnalyticsQueryParams,
): Promise<OccupancyCurveAnalytics> {
  return apiRequest<OccupancyCurveAnalytics>(
    `/api/v1/management/analytics/occupancy-curve${buildQuery(params)}`,
    {},
  );
}
