export { BeachesPage } from "@/features/beaches/pages/BeachesPage";
export { BeachDetailPage } from "@/features/beaches/pages/BeachDetailPage";
export { RiskZonesManagementPage } from "@/features/beaches/pages/RiskZonesManagementPage";
export { BeachSheet } from "@/features/beaches/components/BeachSheet";
export { RiskZoneSheet } from "@/features/beaches/components/RiskZoneSheet";
export { useNearbyBeaches } from "@/features/beaches/hooks/use-nearby-beaches";
export {
  useBeachSearch,
  type BeachSearchState,
} from "@/features/beaches/hooks/use-beach-search";
export { useOccupancyCollector } from "@/features/beaches/hooks/use-occupancy-collector";
export type {
  BeachesOutletContext,
  NearbyBeachesState,
  NearbyBeachesStatus,
} from "@/features/beaches/hooks/use-nearby-beaches";
export { useBeachMap } from "@/features/beaches/hooks/use-beach-map";
export {
  useRiskZones,
  type RiskZonesState,
  type RiskZonesStatus,
} from "@/features/beaches/hooks/use-risk-zones";
export { areaShapes, sectorShapes } from "@/features/beaches/lib/beach-map";
export {
  createRiskZone,
  deleteRiskZone,
  fetchManageRiskZones,
  fetchRiskZoneBeaches,
  riskZoneErrorMessage,
  setRiskZoneActive,
  confirmRiskZone,
  updateRiskZone,
} from "@/features/beaches/api/risk-zones";
export {
  BEACH_KIND_LABEL,
  RISK_PERSISTENCE_LABEL,
  RISK_TYPE_COLOR,
  RISK_TYPE_LABEL,
  boundsTuple,
  sectorLabel,
  type Beach,
  type BeachDetail,
  type BeachKind,
  type BeachMap,
  type BeachMapBounds,
  type BeachMapSector,
  type BeachPolygon,
  type BeachPosition,
  type BeachSector,
  type BoundsTuple,
  type NearbyBeaches,
  type PublicSearchHit,
  type PublicSearchResponse,
  type SearchResultKind,
  type RiskPersistence,
  type RiskType,
  type RiskZoneBeachOption,
  type RiskZoneCollection,
  type RiskZoneInput,
  type RiskZoneProperties,
  type RiskZoneView,
} from "@/features/beaches/types";
