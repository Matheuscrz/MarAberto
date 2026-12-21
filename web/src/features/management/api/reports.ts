import { apiRequest, apiRequestBlob } from "@/shared/lib/api-client";
import type { HeatmapLayer, TimeGranularity } from "./analytics";

export type ReportStatus = "PENDING" | "PROCESSING" | "READY" | "FAILED" | "EXPIRED";

export interface AnalyticsReport {
  readonly id: string;
  readonly status: ReportStatus;
  readonly periodFrom: string;
  readonly periodTo: string;
  readonly timezone: string;
  readonly beachId: string | null;
  readonly sectorId: string | null;
  readonly scopeLabel: string;
  readonly granularity: TimeGranularity;
  readonly heatmapLayer: HeatmapLayer;
  readonly heatmapNature: string | null;
  readonly heatmapCellMeters: number;
  readonly sizeBytes: number | null;
  readonly filename: string;
  readonly attempts: number;
  readonly errorMessage: string | null;
  readonly createdAt: string;
  readonly startedAt: string | null;
  readonly completedAt: string | null;
  readonly expiresAt: string | null;
  readonly downloadUrl: string | null;
}

export interface CreateAnalyticsReportRequest {
  readonly from: string;
  readonly to: string;
  readonly beachId?: string;
  readonly sectorId?: string;
  readonly tz?: string;
  readonly granularity?: TimeGranularity;
  readonly heatmapLayer?: HeatmapLayer;
  readonly heatmapNature?: string;
  readonly cellMeters?: number;
}

export function fetchAnalyticsReports(): Promise<readonly AnalyticsReport[]> {
  return apiRequest<readonly AnalyticsReport[]>(
    "/api/v1/management/analytics/reports",
    {},
  );
}

export function createAnalyticsReport(
  request: CreateAnalyticsReportRequest,
): Promise<AnalyticsReport> {
  return apiRequest<AnalyticsReport>("/api/v1/management/analytics/reports", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(request),
  });
}

export function downloadAnalyticsReport(reportId: string): Promise<Blob> {
  return apiRequestBlob(
    `/api/v1/management/analytics/reports/${reportId}/download`,
    {},
    // PDFs grandes podem levar mais que o timeout padrão das telas.
    60000,
  );
}

export function isReportInProgress(status: ReportStatus): boolean {
  return status === "PENDING" || status === "PROCESSING";
}
