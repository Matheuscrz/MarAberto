import { useEffect, useState } from "react";
import { ArrowDown, ArrowUp, CloudSun, Droplets, Waves, Wind } from "lucide-react";
import {
  fetchBeachWeather,
  type BeachWeatherResponse,
} from "@/features/beaches/api/weather";
import {
  fetchBeachTides,
  type BeachTideResponse,
  type TideEvent,
} from "@/features/beaches/api/tides";
import { sanitizeText } from "@/shared/lib/sanitize";

function formatClockTime(iso: string | null): string {
  if (!iso) return "";
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return "";
  return date.toLocaleTimeString("pt-BR", {
    hour: "2-digit",
    minute: "2-digit",
  });
}

function describeCurrentTide(events: TideEvent[]): {
  phase: string;
  detail: string;
} | null {
  if (events.length === 0) return null;
  const now = new Date();
  const nowMinutes = now.getHours() * 60 + now.getMinutes();

  const parsed = events
    .map((ev) => {
      const [h, m] = ev.time.split(":").map(Number);
      const mins = Number.isFinite(h) && Number.isFinite(m) ? h * 60 + m : -1;
      return { ...ev, mins };
    })
    .filter((ev) => ev.mins >= 0)
    .sort((a, b) => a.mins - b.mins);

  if (parsed.length === 0) return null;

  const next = parsed.find((ev) => ev.mins >= nowMinutes);
  if (next) {
    const diff = next.mins - nowMinutes;
    if (diff <= 30) {
      return next.type === "HIGH"
        ? {
            phase: "Maré cheia (pico)",
            detail: `Pico de maré alta às ${next.time} (${next.levelMeters.toFixed(2)} m).`,
          }
        : {
            phase: "Maré seca (mínima)",
            detail: `Mínima de maré baixa às ${next.time} (${next.levelMeters.toFixed(2)} m).`,
          };
    }
    return next.type === "HIGH"
      ? {
          phase: "Maré enchente (subindo)",
          detail: `Água avançando na areia até às ${next.time} (${next.levelMeters.toFixed(2)} m).`,
        }
      : {
          phase: "Maré vazante (recuando)",
          detail: `Água recuando até às ${next.time} (${next.levelMeters.toFixed(2)} m).`,
        };
  }

  const last = parsed.at(-1)!;
  return last.type === "HIGH"
    ? {
        phase: "Maré vazante (recuando)",
        detail: `Último pico foi às ${last.time} (${last.levelMeters.toFixed(2)} m).`,
      }
    : {
        phase: "Maré enchente (subindo)",
        detail: `Última mínima foi às ${last.time} (${last.levelMeters.toFixed(2)} m).`,
      };
}

export function BeachWeatherCard({ beachId }: { readonly beachId: string }) {
  const [weather, setWeather] = useState<BeachWeatherResponse | null>(null);
  const [tides, setTides] = useState<BeachTideResponse | null>(null);

  useEffect(() => {
    let cancelled = false;
    void (async () => {
      const [weatherResult, tideResult] = await Promise.all([
        fetchBeachWeather(beachId).catch(() => null),
        fetchBeachTides(beachId).catch(() => null),
      ]);
      if (!cancelled) {
        setWeather(weatherResult);
        setTides(tideResult);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [beachId]);

  const showWeather = weather?.enabled === true;
  const showTides = tides?.available === true && tides.events.length > 0;
  const tideStatus = showTides ? describeCurrentTide(tides.events) : null;

  if (!showWeather && !showTides) {
    return null;
  }

  const tideBlock = showTides ? (
    <section
      aria-label="Tábua de marés"
      className="mt-3 rounded-xl border border-ocean-900/10 bg-white p-3.5"
    >
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-1.5 text-xs font-semibold text-ocean-950">
          <Waves aria-hidden="true" className="size-4 text-ocean-700" />
          <span>Tábua de marés</span>
        </div>
        {tides.stale ? (
          <span className="rounded-md bg-amber-100 px-2 py-0.5 text-[11px] font-medium text-amber-900">
            Desatualizado
          </span>
        ) : null}
      </div>
      {tides.harborName ? (
        <p className="mt-1 text-[11px] text-ocean-600">
          {sanitizeText(tides.harborName, 80)}
          {tides.institution ? ` · ${sanitizeText(tides.institution, 20)}` : ""}
        </p>
      ) : null}
      {tideStatus ? (
        <div className="mt-2 rounded-lg border border-ocean-900/10 bg-ocean-50/70 px-2.5 py-2">
          <div className="text-xs font-semibold text-ocean-950">
            {tideStatus.phase}
          </div>
          <p className="mt-0.5 text-[11px] text-ocean-700">
            {tideStatus.detail}
          </p>
        </div>
      ) : null}
      <div className="mt-2.5 grid grid-cols-2 gap-1.5 sm:grid-cols-4">
        {tides.events.slice(0, 4).map((ev) => (
          <div
            key={`${ev.time}-${ev.levelMeters}`}
            className="rounded-lg bg-ocean-50/60 px-2.5 py-1.5"
          >
            <div className="flex items-center justify-between text-[11px] text-ocean-700">
              <span className="font-mono tabular-nums">{ev.time}</span>
              {ev.type === "HIGH" ? (
                <ArrowUp aria-label="Maré alta" className="size-3 text-ocean-800" />
              ) : (
                <ArrowDown aria-label="Maré baixa" className="size-3 text-ocean-500" />
              )}
            </div>
            <div className="mt-0.5 font-mono text-xs font-semibold tabular-nums text-ocean-950">
              {ev.levelMeters.toFixed(2)} m
            </div>
            <div className="text-[10px] text-ocean-600">
              {ev.type === "HIGH" ? "Maré alta" : "Maré baixa"}
            </div>
          </div>
        ))}
      </div>
    </section>
  ) : null;

  if (!showWeather) {
    return tideBlock;
  }

  if (!weather.available || !weather.current) {
    return (
      <>
        <section className="mt-3 rounded-xl border border-ocean-900/10 bg-ocean-50/50 p-3 text-xs text-ocean-700">
          Condições climáticas temporariamente indisponíveis para esta área.
        </section>
        {tideBlock}
      </>
    );
  }

  const { current, recommendations, forecast, stale, fetchedAt } = weather;
  const updatedLabel = formatClockTime(fetchedAt);

  return (
    <>
    <section
      aria-label="Condições climáticas"
      className="mt-3 rounded-xl border border-ocean-900/10 bg-white p-3.5"
    >
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-1.5 text-xs font-semibold text-ocean-950">
          <CloudSun aria-hidden="true" className="size-4 text-ocean-700" />
          <span>Clima no local</span>
        </div>
        <div className="flex items-center gap-2">
          {stale ? (
            <span className="rounded-md bg-amber-100 px-2 py-0.5 text-[11px] font-medium text-amber-900">
              Desatualizado
            </span>
          ) : null}
          {updatedLabel ? (
            <span className="font-mono text-[11px] tabular-nums text-ocean-600">
              {updatedLabel}
            </span>
          ) : null}
        </div>
      </div>

      <div className="mt-2.5 flex items-baseline justify-between gap-3">
        <div>
          <span className="font-mono text-2xl font-semibold tabular-nums text-ocean-950">
            {current.temperatureC != null ? `${Math.round(current.temperatureC)}°C` : "—"}
          </span>
          {current.conditionLabel ? (
            <span className="ml-2 text-xs text-ocean-700">
              {sanitizeText(current.conditionLabel, 60)}
            </span>
          ) : null}
        </div>

        <div className="flex items-center gap-3 text-xs text-ocean-800">
          {current.windSpeedKmh != null ? (
            <span className="inline-flex items-center gap-1 font-mono tabular-nums">
              <Wind aria-hidden="true" className="size-3.5 text-ocean-600" />
              {Math.round(current.windSpeedKmh)} km/h
            </span>
          ) : null}
          {current.humidityPercent != null ? (
            <span className="inline-flex items-center gap-1 font-mono tabular-nums">
              <Droplets aria-hidden="true" className="size-3.5 text-ocean-600" />
              {current.humidityPercent}%
            </span>
          ) : null}
        </div>
      </div>

      {forecast.length > 0 ? (
        <div className="mt-3 grid grid-cols-4 gap-1.5 border-t border-ocean-900/10 pt-2.5">
          {forecast.slice(0, 4).map((slot, index) => (
            <div
              key={slot.time ?? index}
              className="rounded-lg bg-ocean-50/60 px-2 py-1.5 text-center"
            >
              <div className="font-mono text-[11px] tabular-nums text-ocean-600">
                {formatClockTime(slot.time) || "+3h"}
              </div>
              <div className="mt-0.5 font-mono text-xs font-semibold tabular-nums text-ocean-950">
                {slot.temperatureC != null ? `${Math.round(slot.temperatureC)}°` : "—"}
              </div>
              {slot.precipitationProbabilityPercent != null ? (
                <div className="font-mono text-[10px] tabular-nums text-ocean-700">
                  {slot.precipitationProbabilityPercent}% chuva
                </div>
              ) : null}
            </div>
          ))}
        </div>
      ) : null}

      {recommendations.length > 0 ? (
        <ul className="mt-2.5 grid gap-1 border-t border-ocean-900/10 pt-2.5 text-xs leading-relaxed text-ocean-800">
          {recommendations.map((rec) => (
            <li key={rec}>• {sanitizeText(rec, 180)}</li>
          ))}
        </ul>
      ) : null}
    </section>
    {tideBlock}
    </>
  );
}
