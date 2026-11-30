/**
 * Distância entre dois pontos WGS84.
 *
 * <p>Serve para o console mostrar "a X m de você" ao escolher onde abrir o
 * plantão e ao localizar uma estrutura em campo. A conta é a de haversine:
 * suficiente para distâncias curtas e sem dependência nova.
 */
export interface Coordinates {
  readonly latitude: number;
  readonly longitude: number;
}

const EARTH_RADIUS_M = 6_371_000;

export function distanceMetersBetween(
  from: Coordinates,
  to: Coordinates,
): number {
  const toRadians = (degrees: number) => (degrees * Math.PI) / 180;
  const deltaLatitude = toRadians(to.latitude - from.latitude);
  const deltaLongitude = toRadians(to.longitude - from.longitude);
  const latitudeFrom = toRadians(from.latitude);
  const latitudeTo = toRadians(to.latitude);

  const haversine =
    Math.sin(deltaLatitude / 2) ** 2 +
    Math.cos(latitudeFrom) *
      Math.cos(latitudeTo) *
      Math.sin(deltaLongitude / 2) ** 2;

  return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1, Math.sqrt(haversine)));
}

export const PUBLIC_MAP_RADIUS_METERS = 30_000;

export function proximityQuery(
  coords: Coordinates | null | undefined,
  radiusMeters: number = PUBLIC_MAP_RADIUS_METERS,
): string {
  if (!coords) return "";
  const params = new URLSearchParams({
    lat: coords.latitude.toFixed(5),
    lon: coords.longitude.toFixed(5),
    radiusM: String(radiusMeters),
  });
  return `?${params.toString()}`;
}

export function boundingBoxQuery(
  coords: Coordinates | null | undefined,
  radiusMeters: number = PUBLIC_MAP_RADIUS_METERS,
): string {
  if (!coords) return "";
  const radiusKm = radiusMeters / 1000;
  const deltaLat = radiusKm / 111.32;
  const cosLat = Math.max(0.1, Math.cos((coords.latitude * Math.PI) / 180));
  const deltaLon = radiusKm / (111.32 * cosLat);
  const params = new URLSearchParams({
    west: (coords.longitude - deltaLon).toFixed(5),
    south: (coords.latitude - deltaLat).toFixed(5),
    east: (coords.longitude + deltaLon).toFixed(5),
    north: (coords.latitude + deltaLat).toFixed(5),
  });
  return `?${params.toString()}`;
}
