import { useEffect, useRef, useState } from "react";
import { RotateCcw, Trash2 } from "lucide-react";
import "maplibre-gl/dist/maplibre-gl.css";
import { Map as MlMap, setWorkerUrl, type GeoJSONSource } from "maplibre-gl";
import maplibreWorkerUrl from "maplibre-gl/dist/maplibre-gl-worker.mjs?url";
import type { FeatureCollection, MultiPolygon, Point, Polygon } from "geojson";
import {
  DEFAULT_MAP_BOUNDS,
  DEFAULT_MAP_CENTER,
  buildMapStyle,
  ensurePmtilesProtocol,
} from "@/features/map/lib/map-style";

setWorkerUrl(maplibreWorkerUrl);

type RingPoint = readonly [number, number];

interface RiskZonePolygonPickerProps {
  readonly value: Polygon | null;
  readonly color: string;
  readonly beachBoundary?: Polygon | MultiPolygon | null;
  readonly focusBbox?: readonly [number, number, number, number] | null;
  readonly onChange: (polygon: Polygon | null) => void;
}

const EMPTY_COLLECTION: FeatureCollection = {
  type: "FeatureCollection",
  features: [],
};

function pointsFromPolygon(polygon: Polygon | null): RingPoint[] {
  const ring = polygon?.coordinates?.[0];
  if (!ring || ring.length < 4) return [];
  return ring.slice(0, -1).map(([lon, lat]) => [lon, lat] as const);
}

function polygonFromPoints(points: readonly RingPoint[]): Polygon | null {
  if (points.length < 3) return null;
  const closed = [...points, points[0]].map(([lon, lat]) => [lon, lat]);
  return {
    type: "Polygon",
    coordinates: [closed],
  };
}

/**
 * Seletor interativo de polígono no mapa para delimitar zonas de risco.
 * Clique no mapa para adicionar vértices (mínimo 3 pontos fecham a área).
 */
export function RiskZonePolygonPicker({
  value,
  color,
  beachBoundary = null,
  focusBbox = null,
  onChange,
}: RiskZonePolygonPickerProps) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<MlMap | null>(null);
  const [ready, setReady] = useState(false);

  const [draftPoints, setDraftPoints] = useState<readonly RingPoint[]>(() =>
    pointsFromPolygon(value),
  );

  const onChangeRef = useRef(onChange);
  useEffect(() => {
    onChangeRef.current = onChange;
  }, [onChange]);

  const draftRef = useRef(draftPoints);
  useEffect(() => {
    draftRef.current = draftPoints;
  }, [draftPoints]);

  useEffect(() => {
    const container = containerRef.current;
    if (!container || mapRef.current) return;

    let cancelled = false;
    let map: MlMap | null = null;

    void (async () => {
      const pmtilesUrl = import.meta.env.VITE_PMTILES_URL as string | undefined;
      await ensurePmtilesProtocol(pmtilesUrl);
      if (cancelled) return;

      const instance = new MlMap({
        container,
        style: buildMapStyle(pmtilesUrl),
        ...(DEFAULT_MAP_BOUNDS
          ? {
              bounds: DEFAULT_MAP_BOUNDS,
              fitBoundsOptions: { padding: 32, animate: false },
            }
          : {
              center: DEFAULT_MAP_CENTER,
              zoom: 12,
            }),
        attributionControl: false,
      });
      map = instance;
      mapRef.current = instance;

      instance.on("load", () => {
        if (cancelled) return;
        instance.addSource("picker-beach", { type: "geojson", data: EMPTY_COLLECTION });
        instance.addLayer({
          id: "picker-beach-fill",
          type: "fill",
          source: "picker-beach",
          paint: { "fill-color": "#228aa8", "fill-opacity": 0.08 },
        });
        instance.addLayer({
          id: "picker-beach-line",
          type: "line",
          source: "picker-beach",
          paint: { "line-color": "#0d2836", "line-width": 2, "line-opacity": 0.6 },
        });

        instance.addSource("picker-zone", { type: "geojson", data: EMPTY_COLLECTION });
        instance.addLayer({
          id: "picker-zone-fill",
          type: "fill",
          source: "picker-zone",
          paint: { "fill-color": color, "fill-opacity": 0.28 },
        });
        instance.addLayer({
          id: "picker-zone-line",
          type: "line",
          source: "picker-zone",
          paint: { "line-color": color, "line-width": 2.5 },
        });

        instance.addSource("picker-points", { type: "geojson", data: EMPTY_COLLECTION });
        instance.addLayer({
          id: "picker-points-circle",
          type: "circle",
          source: "picker-points",
          paint: {
            "circle-radius": 5,
            "circle-color": "#ffffff",
            "circle-stroke-color": color,
            "circle-stroke-width": 2.5,
          },
        });

        setReady(true);
      });

      instance.on("click", (event) => {
        const next: RingPoint[] = [
          ...draftRef.current,
          [
            Number(event.lngLat.lng.toFixed(6)),
            Number(event.lngLat.lat.toFixed(6)),
          ],
        ];
        setDraftPoints(next);
        onChangeRef.current(polygonFromPoints(next));
      });
    })();

    return () => {
      cancelled = true;
      map?.remove();
      mapRef.current = null;
      setReady(false);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    const map = mapRef.current;
    if (!map || !ready) return;
    map.setPaintProperty("picker-zone-fill", "fill-color", color);
    map.setPaintProperty("picker-zone-line", "line-color", color);
    map.setPaintProperty("picker-points-circle", "circle-stroke-color", color);
  }, [color, ready]);

  useEffect(() => {
    const map = mapRef.current;
    if (!map || !ready) return;

    const beachData: FeatureCollection = beachBoundary
      ? {
          type: "FeatureCollection",
          features: [{ type: "Feature", properties: {}, geometry: beachBoundary }],
        }
      : EMPTY_COLLECTION;
    (map.getSource("picker-beach") as GeoJSONSource | undefined)?.setData(
      beachData,
    );
  }, [beachBoundary, ready]);

  useEffect(() => {
    const map = mapRef.current;
    if (!map || !ready || !focusBbox) return;
    map.fitBounds(
      [
        [focusBbox[0], focusBbox[1]],
        [focusBbox[2], focusBbox[3]],
      ],
      { padding: 36, maxZoom: 16, duration: 500 },
    );
  }, [focusBbox, ready]);

  useEffect(() => {
    const map = mapRef.current;
    if (!map || !ready) return;

    const polygon = polygonFromPoints(draftPoints);
    const zoneData: FeatureCollection = polygon
      ? {
          type: "FeatureCollection",
          features: [{ type: "Feature", properties: {}, geometry: polygon }],
        }
      : EMPTY_COLLECTION;
    (map.getSource("picker-zone") as GeoJSONSource | undefined)?.setData(
      zoneData,
    );

    const pointsData: FeatureCollection<Point> = {
      type: "FeatureCollection",
      features: draftPoints.map(([lon, lat]) => ({
        type: "Feature",
        properties: {},
        geometry: { type: "Point", coordinates: [lon, lat] },
      })),
    };
    (map.getSource("picker-points") as GeoJSONSource | undefined)?.setData(
      pointsData,
    );
  }, [draftPoints, ready]);

  const undoPoint = () => {
    if (draftPoints.length === 0) return;
    const next = draftPoints.slice(0, -1);
    setDraftPoints(next);
    onChange(polygonFromPoints(next));
  };

  const clearPoints = () => {
    setDraftPoints([]);
    onChange(null);
  };

  return (
    <div className="grid gap-2">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-xs text-ocean-700">
          Clique no mapa para marcar os vértices da área ({draftPoints.length}{" "}
          {draftPoints.length === 1 ? "ponto" : "pontos"}; mínimo 3).
        </p>
        <div className="flex items-center gap-1.5">
          <button
            type="button"
            disabled={draftPoints.length === 0}
            onClick={undoPoint}
            className="inline-flex min-h-8 items-center gap-1 rounded-lg border border-ocean-200 bg-white px-2.5 text-xs font-bold text-ocean-800 hover:bg-ocean-50 disabled:opacity-50"
          >
            <RotateCcw aria-hidden="true" className="size-3.5" />
            Desfazer
          </button>
          <button
            type="button"
            disabled={draftPoints.length === 0}
            onClick={clearPoints}
            className="inline-flex min-h-8 items-center gap-1 rounded-lg border border-coral-200 bg-white px-2.5 text-xs font-bold text-coral-700 hover:bg-coral-50 disabled:opacity-50"
          >
            <Trash2 aria-hidden="true" className="size-3.5" />
            Limpar
          </button>
        </div>
      </div>

      <div
        ref={containerRef}
        className="h-72 w-full cursor-crosshair overflow-hidden rounded-xl border border-ocean-200 bg-ocean-100"
      />
    </div>
  );
}
