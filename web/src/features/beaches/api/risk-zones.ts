import { ApiError, apiRequest } from "@/shared/lib/api-client";
import type {
  RiskZoneBeachOption,
  RiskZoneInput,
  RiskZoneView,
} from "@/features/beaches/types";

const BASE = "/api/v1/operations/risk-zones";

export async function fetchManageRiskZones(
  beachId?: string,
): Promise<readonly RiskZoneView[]> {
  const query = beachId ? `?beachId=${encodeURIComponent(beachId)}` : "";
  return apiRequest<readonly RiskZoneView[]>(`${BASE}${query}`, {});
}

export async function fetchRiskZoneBeaches(): Promise<
  readonly RiskZoneBeachOption[]
> {
  return apiRequest<readonly RiskZoneBeachOption[]>(`${BASE}/beaches`, {});
}

export async function createRiskZone(
  input: RiskZoneInput,
): Promise<RiskZoneView> {
  return apiRequest<RiskZoneView>(BASE, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(input),
  });
}

export async function updateRiskZone(
  id: string,
  input: RiskZoneInput,
): Promise<RiskZoneView> {
  return apiRequest<RiskZoneView>(`${BASE}/${encodeURIComponent(id)}`, {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(input),
  });
}

export async function setRiskZoneActive(
  id: string,
  active: boolean,
): Promise<RiskZoneView> {
  return apiRequest<RiskZoneView>(
    `${BASE}/${encodeURIComponent(id)}/active`,
    {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ active }),
    },
  );
}

export async function confirmRiskZone(id: string): Promise<RiskZoneView> {
  return apiRequest<RiskZoneView>(
    `${BASE}/${encodeURIComponent(id)}/confirm`,
    {
      method: "POST",
    },
  );
}

export async function deleteRiskZone(id: string): Promise<void> {
  await apiRequest<void>(`${BASE}/${encodeURIComponent(id)}`, {
    method: "DELETE",
  });
}

export function riskZoneErrorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    return (
      error.problem?.detail ??
      error.problem?.title ??
      (error.network
        ? "Sem conexão com o servidor."
        : "Não foi possível salvar a zona de risco.")
    );
  }
  return "Não foi possível salvar a zona de risco.";
}
