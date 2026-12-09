import { useEffect, useState } from "react";
import { searchBeaches } from "@/features/beaches/api/beaches";
import type { PublicSearchHit } from "@/features/beaches/types";
import type { DevicePosition } from "@/shared/lib/geolocation";

export interface BeachSearchState {
  readonly results: readonly PublicSearchHit[];
  readonly loading: boolean;
  readonly failed: boolean;
}

interface SearchSnapshot {
  readonly key: string;
  readonly results: readonly PublicSearchHit[];
  readonly failed: boolean;
}

const EMPTY_RESULTS: readonly PublicSearchHit[] = [];
const DEBOUNCE_MS = 220;

/**
 * Busca tolerante a acentos e erros de digitação para praias e setores.
 */
export function useBeachSearch(
  query: string,
  coords: DevicePosition | null,
  enabled = true,
): BeachSearchState {
  const trimmed = query.trim();
  const lat = coords?.latitude ?? null;
  const lon = coords?.longitude ?? null;
  const active = enabled && trimmed.length > 0;
  const currentKey = active ? `${trimmed}|${lat ?? ""}|${lon ?? ""}` : "";

  const [snapshot, setSnapshot] = useState<SearchSnapshot>({
    key: "",
    results: EMPTY_RESULTS,
    failed: false,
  });

  useEffect(() => {
    if (!active) {
      return;
    }

    const controller = new AbortController();
    const timer = window.setTimeout(() => {
      const pos =
        lat !== null && lon !== null
          ? { latitude: lat, longitude: lon, accuracyMeters: 0 }
          : null;
      void searchBeaches(trimmed, pos, 8, controller.signal)
        .then((hits) => {
          if (!controller.signal.aborted) {
            setSnapshot({ key: currentKey, results: hits, failed: false });
          }
        })
        .catch(() => {
          if (!controller.signal.aborted) {
            setSnapshot({ key: currentKey, results: EMPTY_RESULTS, failed: true });
          }
        });
    }, DEBOUNCE_MS);

    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [active, currentKey, trimmed, lat, lon]);

  if (!active) {
    return { results: EMPTY_RESULTS, loading: false, failed: false };
  }

  return {
    results: snapshot.key === currentKey ? snapshot.results : EMPTY_RESULTS,
    loading: snapshot.key !== currentKey,
    failed: snapshot.key === currentKey ? snapshot.failed : false,
  };
}
