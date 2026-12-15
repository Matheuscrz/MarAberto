import { apiRequest } from "@/shared/lib/api-client";

export type WeatherProviderType = "OPENWEATHER" | "GOOGLE_WEATHER";

export interface AdminWeatherConfig {
  enabled: boolean;
  provider: WeatherProviderType;
  hasApiKey: boolean;
  maskedApiKey: string | null;
  cacheTtlMinutes: number;
  dailyLimit: number;
  dailyCallsCount: number;
  quotaDate: string;
  updatedAt: string;
}

export interface UpdateAdminWeatherConfigRequest {
  enabled: boolean;
  provider: WeatherProviderType;
  apiKey?: string;
  cacheTtlMinutes: number;
  dailyLimit: number;
}

export function fetchAdminWeatherConfig(): Promise<AdminWeatherConfig> {
  return apiRequest<AdminWeatherConfig>("/api/v1/admin/weather-config", {
    method: "GET",
  });
}

export function updateAdminWeatherConfig(
  payload: UpdateAdminWeatherConfigRequest,
): Promise<AdminWeatherConfig> {
  return apiRequest<AdminWeatherConfig>("/api/v1/admin/weather-config", {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload),
  });
}
