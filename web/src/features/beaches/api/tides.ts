import { apiRequest } from "@/shared/lib/api-client";

export interface TideEvent {
  time: string;
  levelMeters: number;
  type: "HIGH" | "LOW";
}

export interface BeachTideResponse {
  available: boolean;
  stale: boolean;
  harborName: string | null;
  state: string | null;
  institution: string | null;
  meanLevelMeters: number | null;
  fetchedAt: string | null;
  events: TideEvent[];
}

export function fetchBeachTides(beachId: string): Promise<BeachTideResponse> {
  return apiRequest<BeachTideResponse>(`/api/v1/tides/beaches/${beachId}`, {
    method: "GET",
  });
}
