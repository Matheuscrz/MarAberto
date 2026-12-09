import { useEffect, useRef, useState } from "react";
import "maplibre-gl/dist/maplibre-gl.css";
import {
  LngLatBounds,
  Map as MlMap,
  NavigationControl,
  Popup,
  setWorkerUrl,
  type GeoJSONSource,
} from "maplibre-gl";
import maplibreWorkerUrl from "maplibre-gl/dist/maplibre-gl-worker.mjs?url";
import type { FeatureCollection, Point } from "geojson";
import {
  DEFAULT_MAP_BOUNDS,
  DEFAULT_MAP_CENTER,
  buildMapStyle,
} from "@/features/map/lib/map-style";

setWorkerUrl(maplibreWorkerUrl);

export interface HeatmapPoint {
  readonly latitude: number;
  readonly longitude: number;
  readonly count: number;
  readonly weight: number;
  readonly avgResponseSeconds: number | null;
}

interface HeatmapMapProps {
  readonly cells: readonly HeatmapPoint[];
  readonly cellMeters: number;
  readonly emptyLabel?: string;
}

const SOURCE_ID = "analytics-heatmap-source";
const HEAT_LAYER_ID = "analytics-heatmap-heat";
const POINT_LAYER_ID = "analytics-heatmap-points";

const EMPTY_COLLECTION: FeatureCollection<Point> = {
  type: "FeatureCollection",
  features: [],
};

function toGeoJson(cells: readonly HeatmapPoint[]): FeatureCollection<Point> {
  return {
    type: "FeatureCollection",
    features: cells.map((cell) => ({
      type: "Feature",
      geometry: {
        type: "Point",
        coordinates: [cell.longitude, cell.latitude],
      },
      properties: {
        count: cell.count,
        weight: cell.weight,
        avgResponseSeconds: cell.avgResponseSeconds,
      },
    })),
  };
}

/**
 * Mapa de calor MapLibre GL sobre grade espacial agregada (RF16).
 *
 * <p>Nunca renderiza coordenadas individuais de cidadãos: cada feição é o centro
 * de uma célula agregada via {@code ST_SnapToGrid} no servidor.
 */
export function HeatmapMap({
  cells,
  cellMeters,
  emptyLabel = "Sem eventos geolocalizados para esta camada no período selecionado.",
}: HeatmapMapProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<MlMap | null>(null);
  const popupRef = useRef<Popup | null>(null);
  const [ready, setReady] = useState(false);

  useEffect(() => {
    const container = containerRef.current;
    if (!container || mapRef.current) return;

    const pmtilesUrl = import.meta.env.VITE_PMTILES_URL as string | undefined;
    const map = new MlMap({
      container,
      style: buildMapStyle(pmtilesUrl),
      ...(DEFAULT_MAP_BOUNDS
        ? {
            bounds: DEFAULT_MAP_BOUNDS,
            fitBoundsOptions: { padding: 32, animate: false },
          }
        : {
            center: DEFAULT_MAP_CENTER,
            zoom: 11,
          }),
      attributionControl: false,
    });
    map.addControl(new NavigationControl({ showCompass: false }), "top-right");
    mapRef.current = map;

    map.on("load", () => {
      map.addSource(SOURCE_ID, {
        type: "geojson",
        data: EMPTY_COLLECTION,
      });

      map.addLayer({
        id: HEAT_LAYER_ID,
        type: "heatmap",
        source: SOURCE_ID,
        maxzoom: 16,
        paint: {
          "heatmap-weight": [
            "interpolate",
            ["linear"],
            ["get", "weight"],
            0,
            0.15,
            1,
            1,
          ],
          "heatmap-intensity": [
            "interpolate",
            ["linear"],
            ["zoom"],
            9,
            1.1,
            15,
            2.4,
          ],
          "heatmap-color": [
            "interpolate",
            ["linear"],
            ["heatmap-density"],
            0,
            "rgba(33,102,172,0)",
            0.2,
            "rgb(103,169,207)",
            0.45,
            "rgb(253,219,199)",
            0.7,
            "rgb(239,138,98)",
            1,
            "rgb(178,24,43)",
          ],
          "heatmap-radius": [
            "interpolate",
            ["linear"],
            ["zoom"],
            9,
            18,
            14,
            34,
          ],
          "heatmap-opacity": [
            "interpolate",
            ["linear"],
            ["zoom"],
            12,
            0.85,
            16,
            0.35,
          ],
        },
      });

      map.addLayer({
        id: POINT_LAYER_ID,
        type: "circle",
        source: SOURCE_ID,
        minzoom: 11,
        paint: {
          "circle-radius": [
            "interpolate",
            ["linear"],
            ["get", "weight"],
            0,
            5,
            1,
            14,
          ],
          "circle-color": [
            "interpolate",
            ["linear"],
            ["get", "weight"],
            0,
            "#2563eb",
            0.5,
            "#f59e0b",
            1,
            "#dc2626",
          ],
          "circle-stroke-color": "#ffffff",
          "circle-stroke-width": 1.5,
          "circle-opacity": [
            "interpolate",
            ["linear"],
            ["zoom"],
            11,
            0.25,
            13,
            0.85,
          ],
        },
      });

      map.on("mouseenter", POINT_LAYER_ID, () => {
        map.getCanvas().style.cursor = "pointer";
      });
      map.on("mouseleave", POINT_LAYER_ID, () => {
        map.getCanvas().style.cursor = "";
      });

      map.on("click", POINT_LAYER_ID, (event) => {
        const feature = event.features?.[0];
        if (!feature || feature.geometry.type !== "Point") return;
        const [lon, lat] = feature.geometry.coordinates;
        const count = Number(feature.properties?.count ?? 0);
        const avgResp = feature.properties?.avgResponseSeconds;

        popupRef.current?.remove();
        const containerEl = document.createElement("div");
        containerEl.className = "text-xs text-slate-800 space-y-1";
        const titleEl = document.createElement("div");
        titleEl.className = "font-semibold";
        titleEl.textContent = `${count} evento(s) nesta célula`;
        const gridEl = document.createElement("div");
        gridEl.className = "text-slate-600";
        gridEl.textContent = `Grade agregada: ~${cellMeters} m`;
        containerEl.append(titleEl, gridEl);

        if (avgResp !== null && avgResp !== undefined && avgResp !== "null") {
          const respEl = document.createElement("div");
          respEl.className = "text-slate-700";
          respEl.textContent = `ACK médio: ${Math.round(Number(avgResp))} s`;
          containerEl.append(respEl);
        }

        popupRef.current = new Popup({ closeButton: true, maxWidth: "240px" })
          .setLngLat([lon, lat])
          .setDOMContent(containerEl)
          .addTo(map);
      });

      setReady(true);
    });

    return () => {
      popupRef.current?.remove();
      popupRef.current = null;
      map.remove();
      mapRef.current = null;
      setReady(false);
    };
  }, [cellMeters]);

  useEffect(() => {
    const map = mapRef.current;
    if (!map || !ready) return;
    const source = map.getSource(SOURCE_ID) as GeoJSONSource | undefined;
    if (!source) return;
    source.setData(toGeoJson(cells));

    if (cells.length === 1) {
      map.flyTo({
        center: [cells[0].longitude, cells[0].latitude],
        zoom: 13,
        duration: 450,
      });
    } else if (cells.length > 1) {
      const bounds = new LngLatBounds();
      for (const cell of cells) {
        bounds.extend([cell.longitude, cell.latitude]);
      }
      map.fitBounds(bounds, { padding: 48, maxZoom: 14, duration: 450 });
    }
  }, [cells, ready]);

  return (
    <div className="relative h-[460px] w-full overflow-hidden rounded-xl border border-slate-200 bg-slate-100">
      <div ref={containerRef} className="h-full w-full" />
      {cells.length === 0 && (
        <div className="pointer-events-none absolute inset-0 flex items-center justify-center bg-slate-900/15 p-4">
          <div className="rounded-lg bg-white/95 px-4 py-2.5 text-center text-sm font-medium text-slate-700 shadow">
            {emptyLabel}
          </div>
        </div>
      )}
    </div>
  );
}
