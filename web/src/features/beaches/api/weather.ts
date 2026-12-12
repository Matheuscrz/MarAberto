import { apiRequest } from "@/shared/lib/api-client";

export interface CurrentWeather {
  temperatureC: number | null;
  feelsLikeC: number | null;
  humidityPercent: number | null;
  windSpeedKmh: number | null;
  windGustKmh: number | null;
  windDirectionDeg: number | null;
  uvIndex: number | null;
  conditionCode: string | null;
  conditionLabel: string | null;
}

export interface WeatherForecastSlot {
  time: string | null;
  temperatureC: number | null;
  precipitationProbabilityPercent: number | null;
  windSpeedKmh: number | null;
  conditionLabel: string | null;
}

export interface BeachWeatherResponse {
  enabled: boolean;
  available: boolean;
  stale: boolean;
  provider: "OPENWEATHER" | "GOOGLE_WEATHER" | null;
  fetchedAt: string | null;
  expiresAt: string | null;
  current: CurrentWeather | null;
  forecast: WeatherForecastSlot[];
  recommendations: string[];
}

export function fetchBeachWeather(beachId: string): Promise<BeachWeatherResponse> {
  return apiRequest<BeachWeatherResponse>(`/api/v1/beaches/${beachId}/weather`, {
    method: "GET",
  });
}
