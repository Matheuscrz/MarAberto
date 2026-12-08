import { lazy, Suspense, useEffect, useMemo, useRef, useState } from "react";
import {
  NavLink,
  Link,
  Outlet,
  useLocation,
  useNavigate,
  useSearchParams,
} from "react-router-dom";
import {
  AlertTriangle,
  BookOpen,
  Check,
  ChevronDown,
  ChevronUp,
  Flag,
  Grid3X3,
  Info,
  Layers,
  LogIn,
  MapPin,
  MapPinOff,
  Navigation,
  Phone,
  Search,
  Shield,
  Siren,
  X,
} from "lucide-react";
import { OfflineBanner } from "@/app/layout/OfflineBanner";
import { BackendUnavailableBanner } from "@/app/layout/BackendUnavailableBanner";
import { InstallPrompt } from "@/app/layout/InstallPrompt";
import { homePathForRole, useCurrentUser } from "@/features/auth";
import { SosFab } from "@/features/sos";
import {
  BeachSheet,
  RiskZoneSheet,
  areaShapes,
  boundsTuple,
  sectorShapes,
  useBeachMap,
  useBeachSearch,
  useNearbyBeaches,
  useOccupancyCollector,
  useRiskZones,
} from "@/features/beaches";
import type {
  Beach,
  BeachesOutletContext,
  PublicSearchHit,
} from "@/features/beaches";
import { SignalSheet, UnmappedSignalSheet, useSignals, useUnmappedAlerts } from "@/features/signals";
import {
  StationSheet,
  usePublicStations,
  type StationsOutletContext,
} from "@/features/stations";
import { MapLegend, type MapFocus, type MapMarker } from "@/features/map";
import { DEMO_DATA_NOTICE } from "@/shared/lib/notices";
import { FLAG_COLORS } from "@/shared/lib/flags";

const MapView = lazy(() =>
  import("@/features/map/components/MapView").then((m) => ({
    default: m.MapView,
  })),
);

function MapFallback() {
  return (
    <div className="grid h-full w-full place-items-center bg-ocean-100">
      <output className="block font-semibold text-ocean-700">
        Carregando o mapa
      </output>
    </div>
  );
}

const STATION_PREFIX = "station:";
const SIGNAL_PREFIX = "signal:";
const UNMAPPED_PREFIX = "unmapped:";

const quickTabs = [
  { to: "/praias", label: "Praias", icon: MapPin },
  { to: "/guarda-vidas", label: "Guarda-Vidas", icon: Shield },
  { to: "/aprender", label: "Aprender", icon: BookOpen },
  { to: "/sobre", label: "Sobre", icon: Info },
];

export interface HomeOutletContext
  extends BeachesOutletContext,
    StationsOutletContext {
  readonly query: string;
  readonly searchResults: readonly PublicSearchHit[];
  readonly searchLoading: boolean;
  readonly searchFailed: boolean;
  readonly onSelectBeach: (beach: Beach) => void;
  readonly onSelectSearchHit: (hit: PublicSearchHit) => void;
}

/** Camadas ligáveis do mapa público, só em memória (nada vai para storage). */
const PUBLIC_LAYERS = [
  { id: "stations", label: "Postos e bases", hint: "estruturas ativas", icon: Shield },
  { id: "signals", label: "Sinalizações", hint: "bandeiras na validade", icon: Flag },
  { id: "unmapped", label: "Áreas não mapeadas", hint: "alertas em triagem", icon: MapPinOff },
  { id: "risks", label: "Zonas de risco", hint: "correntes e estruturas", icon: AlertTriangle },
  { id: "graticule", label: "Grade", hint: "coordenadas", icon: Grid3X3 },
] as const;

type PublicLayerId = (typeof PUBLIC_LAYERS)[number]["id"];

const ALL_PUBLIC_LAYERS: Record<PublicLayerId, boolean> = {
  stations: true,
  signals: true,
  unmapped: true,
  risks: true,
  graticule: false,
};

export function RootLayout() {
  const { pathname } = useLocation();
  const navigate = useNavigate();
  const user = useCurrentUser();
  const isHome = pathname === "/";
  const isSosRoute = pathname.startsWith("/sos");

  const [layers, setLayers] =
    useState<Record<PublicLayerId, boolean>>(ALL_PUBLIC_LAYERS);
  const [layersOpen, setLayersOpen] = useState(false);
  const [showMarkers, setShowMarkers] = useState(true);
  const [selectedMarkerId, setSelectedMarkerId] = useState<string | null>(null);
  const [selectedRiskZoneId, setSelectedRiskZoneId] = useState<string | null>(null);
  const [manualFocus, setManualFocus] = useState<MapFocus | null>(null);
  const initialFit = useRef(false);

  const [searchQuery, setSearchQuery] = useState("");
  const [searchOpen, setSearchOpen] = useState(false);
  const [privacyNoticeDismissed, setPrivacyNoticeDismissed] = useState(false);

  const [searchParams, setSearchParams] = useSearchParams();
  const beachParam = searchParams.get("praia");
  const sectorParam = searchParams.get("setor");

  // As praias vêm da importação do mapa após consentimento explícito na UI
  // (nunca por prompt automático no carregamento).
  const nearby = useNearbyBeaches({ autoLocate: false });
  const beachSearch = useBeachSearch(searchQuery, nearby.lastCoords, isHome);
  useOccupancyCollector({
    enabled: nearby.locationConsent,
    coords: nearby.lastCoords,
    sectorId: nearby.position?.sectorId ?? null,
  });
  // Postos, bases e bandeiras são decididos pelo servidor: posto e base
  // inativos somem, bandeira vencida não chega nesta resposta. O alerta fora do
  // mapeamento também vem filtrado: pendente de triagem e dentro da validade.
  const { signals } = useSignals(nearby.lastCoords);
  const { alerts: unmappedAlerts } = useUnmappedAlerts(nearby.lastCoords);
  const { stations } = usePublicStations(nearby.lastCoords);
  const { zones: riskZones } = useRiskZones(nearby.lastCoords);

  const isPanelExpanded = !isHome || searchOpen;

  // Composição fica no app: o mapa recebe só marcadores genéricos.
  // Praia não tem marcador; ela é acessada pela lista e pela ficha.
  const markers = useMemo<readonly MapMarker[]>(
    () => [
      ...stations.map((station) => ({
        id: `${STATION_PREFIX}${station.id}`,
        kind:
          station.kind === "MOBILE"
            ? ("STATION_MOBILE" as const)
            : ("STATION_FIXED" as const),
        latitude: station.latitude,
        longitude: station.longitude,
        label: station.name,
      })),
      ...signals.map((signal) => ({
        id: `${SIGNAL_PREFIX}${signal.id}`,
        kind: "SIGNAL" as const,
        latitude: signal.latitude,
        longitude: signal.longitude,
        label: signal.sectorLabel
          ? `${signal.beachName} · ${signal.sectorLabel}`
          : signal.beachName,
        color: FLAG_COLORS[signal.flag],
        hasPhoto: signal.photoUrls.length > 0,
      })),
      // Alerta lançado fora do mapeamento: o pin é o ponto do lançamento, sem
      // praia ou setor. A cor é a que o guarda-vidas lançou.
      ...unmappedAlerts.map((alert) => ({
        id: `${UNMAPPED_PREFIX}${alert.id}`,
        kind: "UNMAPPED_SIGNAL" as const,
        latitude: alert.latitude,
        longitude: alert.longitude,
        label: "Área não mapeada",
        color: FLAG_COLORS[alert.flag],
        hasPhoto: alert.photoUrls.length > 0,
      })),
    ],
    [stations, signals, unmappedAlerts],
  );

  const visibleMarkers = useMemo<readonly MapMarker[]>(
    () =>
      markers.filter((marker) => {
        if (marker.kind === "STATION_FIXED" || marker.kind === "STATION_MOBILE") {
          return layers.stations;
        }
        if (marker.kind === "SIGNAL") return layers.signals;
        if (marker.kind === "UNMAPPED_SIGNAL") return layers.unmapped;
        return true;
      }),
    [markers, layers.stations, layers.signals, layers.unmapped],
  );

  // Primeira carga: enquadra as estruturas do escopo em vez de abrir o Brasil
  // inteiro, onde os pins de uma mesma praia se sobrepõem e ficam sem clique.
  useEffect(() => {
    if (initialFit.current || markers.length === 0) return;
    initialFit.current = true;
    const latitudes = markers.map((marker) => marker.latitude);
    const longitudes = markers.map((marker) => marker.longitude);
    const minLat = Math.min(...latitudes);
    const maxLat = Math.max(...latitudes);
    const minLon = Math.min(...longitudes);
    const maxLon = Math.max(...longitudes);
    setManualFocus({
      kind: "SCOPE",
      id: "initial-scope",
      bbox: [
        minLon === maxLon ? minLon - 0.02 : minLon,
        minLat === maxLat ? minLat - 0.02 : minLat,
        minLon === maxLon ? maxLon + 0.02 : maxLon,
        minLat === maxLat ? maxLat + 0.02 : maxLat,
      ],
    });
  }, [markers]);

  const toggleLayer = (id: PublicLayerId) =>
    setLayers((current) => ({ ...current, [id]: !current[id] }));

  // "Ver tudo" reenquadra as estruturas visíveis sem recarregar o mapa.
  const fitAll = () => {
    const source = visibleMarkers.filter(
      (marker) =>
        marker.kind === "STATION_FIXED" ||
        marker.kind === "STATION_MOBILE" ||
        marker.kind === "SIGNAL",
    );
    if (source.length === 0) return;
    const latitudes = source.map((marker) => marker.latitude);
    const longitudes = source.map((marker) => marker.longitude);
    const minLat = Math.min(...latitudes);
    const maxLat = Math.max(...latitudes);
    const minLon = Math.min(...longitudes);
    const maxLon = Math.max(...longitudes);
    setManualFocus({
      kind: "SCOPE",
      id: `scope-${Date.now()}`,
      bbox: [
        minLon === maxLon ? minLon - 0.02 : minLon,
        minLat === maxLat ? minLat - 0.02 : minLat,
        minLon === maxLon ? maxLon + 0.02 : maxLon,
        minLat === maxLat ? maxLat + 0.02 : maxLat,
      ],
    });
  };

  // A praia selecionada mora na URL (`?praia=<id>`), não em estado paralelo:
  // o link "Ver no mapa" da ficha abre o mapa já enquadrado, sem efeito de
  // sincronização entre URL e estado.
  const selectedBeach = useMemo(
    () => nearby.beaches.find((beach) => beach.id === beachParam) ?? null,
    [nearby.beaches, beachParam],
  );

  // Setor só vale dentro de uma praia; o parâmetro solto é ignorado.
  const selectedSectorId = beachParam ? sectorParam : null;

  const selectedSignal = useMemo(() => {
    if (!selectedMarkerId?.startsWith(SIGNAL_PREFIX)) return null;
    const id = selectedMarkerId.slice(SIGNAL_PREFIX.length);
    return signals.find((signal) => signal.id === id) ?? null;
  }, [selectedMarkerId, signals]);

  const selectedStation = useMemo(() => {
    if (!selectedMarkerId?.startsWith(STATION_PREFIX)) return null;
    const id = selectedMarkerId.slice(STATION_PREFIX.length);
    return stations.find((station) => station.id === id) ?? null;
  }, [selectedMarkerId, stations]);

  const selectedUnmapped = useMemo(() => {
    if (!selectedMarkerId?.startsWith(UNMAPPED_PREFIX)) return null;
    const id = selectedMarkerId.slice(UNMAPPED_PREFIX.length);
    return unmappedAlerts.find((alert) => alert.id === id) ?? null;
  }, [selectedMarkerId, unmappedAlerts]);

  const selectedRiskZone = useMemo(() => {
    if (!selectedRiskZoneId) return null;
    return (
      riskZones.features.find(
        (feature) => feature.properties.id === selectedRiskZoneId,
      )?.properties ?? null
    );
  }, [selectedRiskZoneId, riskZones.features]);

  // Geometria da praia selecionada: buscada uma vez por praia e desenhada pelo mapa.
  const beachMapState = useBeachMap(selectedBeach?.id ?? null);
  const beachMap = beachMapState.map;

  // Setor atual só vale para a praia que contém a pessoa.
  const currentSectorId = useMemo(() => {
    if (!nearby.position || !beachMap) return null;
    return nearby.position.beachId === beachMap.id
      ? nearby.position.sectorId
      : null;
  }, [nearby.position, beachMap]);

  const focus = useMemo<MapFocus | null>(() => {
    if (!beachMap) return null;
    const sector = selectedSectorId
      ? beachMap.sectors.find((item) => item.id === selectedSectorId)
      : undefined;
    if (sector) {
      return { bbox: boundsTuple(sector.bbox), kind: "SECTOR", id: sector.id };
    }
    return { bbox: boundsTuple(beachMap.bbox), kind: "BEACH", id: beachMap.id };
  }, [beachMap, selectedSectorId]);

  const beachArea = useMemo(() => areaShapes(beachMap), [beachMap]);
  const beachSectors = useMemo(
    () => sectorShapes(beachMap, selectedSectorId, currentSectorId),
    [beachMap, selectedSectorId, currentSectorId],
  );

  const clearSelection = () => {
    setSelectedMarkerId(null);
    setSelectedRiskZoneId(null);
    if (beachParam || sectorParam) {
      setSearchParams({}, { replace: true });
    }
  };

  const outletContext = useMemo<HomeOutletContext>(
    () => ({
      query: searchQuery,
      searchResults: beachSearch.results,
      searchLoading: beachSearch.loading,
      searchFailed: beachSearch.failed,
      beaches: nearby.beaches,
      status: nearby.status,
      position: nearby.position,
      message: nearby.message,
      userCoords: nearby.lastCoords,
      locationConsent: nearby.locationConsent,
      onRetryLocation: nearby.retry,
      onSelectBeach: (beach) => {
        setSelectedMarkerId(null);
        setSelectedRiskZoneId(null);
        setManualFocus(null);
        setSearchOpen(false);
        setSearchParams({ praia: beach.id }, { replace: true });
      },
      onSelectSearchHit: (hit) => {
        setSelectedMarkerId(null);
        setSelectedRiskZoneId(null);
        setManualFocus(null);
        setSearchOpen(false);
        if (hit.kind === "SECTOR" && hit.sectorId) {
          setSearchParams(
            { praia: hit.beachId, setor: hit.sectorId },
            { replace: true },
          );
        } else {
          setSearchParams({ praia: hit.beachId }, { replace: true });
        }
      },
      onSelectStation: (station) => {
        const markerId = `${STATION_PREFIX}${station.id}`;
        setLayers((current) =>
          current.stations ? current : { ...current, stations: true },
        );
        setShowMarkers(true);
        setSelectedMarkerId(markerId);
        setSelectedRiskZoneId(null);
        setManualFocus({
          kind: "POINT",
          id: markerId,
          latitude: station.latitude,
          longitude: station.longitude,
          zoom: 16,
        });
        setSearchOpen(false);
        if (beachParam || sectorParam) {
          setSearchParams({}, { replace: true });
        }
        if (!isHome) {
          navigate("/");
        }
      },
    }),
    [
      searchQuery,
      beachSearch.results,
      beachSearch.loading,
      beachSearch.failed,
      nearby.beaches,
      nearby.status,
      nearby.position,
      nearby.message,
      nearby.lastCoords,
      nearby.locationConsent,
      nearby.retry,
      setSearchParams,
      beachParam,
      sectorParam,
      isHome,
      navigate,
    ],
  );

  const handleClosePanel = () => {
    setSearchOpen(false);
    if (!isHome) {
      navigate("/");
    }
  };

  return (
    <div className="relative h-dvh w-screen overflow-hidden bg-ocean-100 text-ocean-950">
      <div className="pointer-events-auto absolute inset-x-0 top-0 z-50">
        <OfflineBanner />
      </div>

      <div className="absolute inset-0 z-0">
        <Suspense fallback={<MapFallback />}>
          <MapView
            markers={visibleMarkers}
            selectedMarkerId={selectedMarkerId}
            onSelectMarker={(id) => {
              if (id) {
                setSelectedMarkerId(id);
                setSelectedRiskZoneId(null);
                setSearchOpen(false);
                const clicked = visibleMarkers.find((m) => m.id === id);
                if (clicked) {
                  setManualFocus({
                    kind: "POINT",
                    id: clicked.id,
                    latitude: clicked.latitude,
                    longitude: clicked.longitude,
                  });
                }
                if (beachParam || sectorParam) {
                  setSearchParams({}, { replace: true });
                }
              } else {
                setSelectedMarkerId(null);
              }
            }}
            onSelectRiskZone={(zoneId) => {
              if (zoneId) {
                setSelectedRiskZoneId(zoneId);
                setSelectedMarkerId(null);
                setSearchOpen(false);
                if (beachParam || sectorParam) {
                  setSearchParams({}, { replace: true });
                }
              } else {
                setSelectedRiskZoneId(null);
              }
            }}
            riskZones={riskZones}
            showRisks={layers.risks}
            showMarkers={showMarkers}
            showGraticule={layers.graticule}
            beachArea={beachArea}
            beachSectors={beachSectors}
            focus={focus ?? manualFocus}
            onLocated={nearby.locateFromPosition}
          />
        </Suspense>
      </div>

      <div className="pointer-events-none absolute inset-x-3 top-3 z-30 flex max-h-[calc(100dvh-1.5rem)] flex-col gap-2 sm:left-4 sm:right-auto sm:w-104">
        <div className="pointer-events-auto flex shrink-0 items-center gap-1.5 rounded-2xl border border-ocean-900/10 bg-white/95 p-1.5 shadow-xl backdrop-blur">
          <div className="relative flex flex-1 items-center pl-1">
            <Search
              aria-hidden="true"
              className="pointer-events-none size-4 shrink-0 text-ocean-500"
            />
            <input
              type="search"
              value={searchQuery}
              maxLength={80}
              onFocus={() => setSearchOpen(true)}
              onChange={(e) => {
                setSearchQuery(e.target.value);
                setSearchOpen(true);
              }}
              placeholder="Buscar no MarAberto..."
              aria-label="Buscar praia ou município"
              className="h-10 w-full bg-transparent pl-2 pr-6 text-sm font-medium text-ocean-950 placeholder:text-ocean-400 focus:outline-none"
            />
            {searchQuery ? (
              <button
                type="button"
                onClick={() => setSearchQuery("")}
                aria-label="Limpar busca"
                className="absolute right-1 grid size-6 place-items-center rounded-full text-ocean-400 hover:bg-ocean-50 hover:text-ocean-700"
              >
                <X aria-hidden="true" className="size-3.5" />
              </button>
            ) : null}
          </div>

          <button
            type="button"
            onClick={() => {
              if (isPanelExpanded) {
                handleClosePanel();
              } else {
                setSearchOpen(true);
              }
            }}
            aria-label={
              isPanelExpanded
                ? "Recolher aba flutuante"
                : "Expandir aba flutuante"
            }
            aria-expanded={isPanelExpanded}
            className="grid size-10 shrink-0 place-items-center rounded-xl text-ocean-700 transition hover:bg-ocean-50"
          >
            {isPanelExpanded ? (
              <ChevronUp aria-hidden="true" className="size-5" />
            ) : (
              <ChevronDown aria-hidden="true" className="size-5" />
            )}
          </button>

          <Link
            to="/sos"
            className="inline-flex h-10 shrink-0 items-center gap-1.5 rounded-xl bg-coral-600 px-3 text-xs font-black text-white shadow-sm transition hover:bg-coral-500"
          >
            <Siren aria-hidden="true" className="size-4" />
            SOS
          </Link>
        </div>

        <div className="pointer-events-auto flex shrink-0 flex-wrap items-center gap-1.5">
          {quickTabs.map((tab) => {
            const Icon = tab.icon;
            return (
              <NavLink
                key={tab.to}
                to={tab.to}
                className={({ isActive }) =>
                  [
                    "inline-flex min-h-8 items-center gap-1.5 rounded-full border px-3 py-1 text-xs font-bold shadow-md backdrop-blur transition",
                    isActive
                      ? "border-ocean-950 bg-ocean-950 text-white"
                      : "border-ocean-900/10 bg-white/95 text-ocean-900 hover:bg-white",
                  ].join(" ")
                }
              >
                <Icon aria-hidden="true" className="size-3.5" />
                {tab.label}
              </NavLink>
            );
          })}

          <button
            type="button"
            aria-pressed={layersOpen}
            aria-expanded={layersOpen}
            onClick={() => setLayersOpen((value) => !value)}
            className={[
              "inline-flex min-h-8 items-center gap-1.5 rounded-full border px-3 py-1 text-xs font-bold shadow-md backdrop-blur transition",
              layersOpen
                ? "border-ocean-900 bg-ocean-900 text-white"
                : "border-ocean-900/10 bg-white/95 text-ocean-900 hover:bg-white",
            ].join(" ")}
          >
            <Layers aria-hidden="true" className="size-3.5" />
            Camadas
          </button>

          {/* Acesso às áreas restritas: um login só, área definida pelo papel. */}
          <Link
            to={user ? homePathForRole(user.role) : "/login"}
            className="inline-flex min-h-8 items-center gap-1.5 rounded-full border border-ocean-300 bg-white/95 px-3 py-1 text-xs font-bold text-ocean-900 shadow-md backdrop-blur transition hover:bg-white"
          >
            <LogIn aria-hidden="true" className="size-3.5" />
            {user ? "Minha área" : "Entrar"}
          </Link>
        </div>

        {layersOpen ? (
          <section
            aria-label="Camadas do mapa"
            className="pointer-events-auto w-64 rounded-2xl border border-ocean-900/10 bg-white/95 p-2.5 shadow-xl backdrop-blur"
          >
            <div className="flex items-center justify-between px-1">
              <h2 className="text-[10px] font-bold uppercase tracking-wider text-ocean-500">
                Camadas
              </h2>
              <button
                type="button"
                onClick={() => setLayersOpen(false)}
                aria-label="Fechar camadas"
                className="grid size-6 place-items-center rounded-lg text-ocean-500 hover:bg-ocean-50"
              >
                <X aria-hidden="true" className="size-3.5" />
              </button>
            </div>
            <ul className="mt-1 grid gap-0.5">
              {PUBLIC_LAYERS.map((layer) => {
                const on = layers[layer.id];
                const Icon = layer.icon;
                return (
                  <li key={layer.id}>
                    <button
                      type="button"
                      aria-pressed={on}
                      onClick={() => toggleLayer(layer.id)}
                      className={[
                        "flex w-full items-center gap-2 rounded-xl px-2 py-1.5 text-left transition",
                        on
                          ? "bg-ocean-950 text-white"
                          : "text-ocean-700 hover:bg-ocean-50",
                      ].join(" ")}
                    >
                      <Icon aria-hidden="true" className="size-3.5 shrink-0" />
                      <span className="min-w-0 flex-1">
                        <span className="block truncate text-[11px] font-bold">
                          {layer.label}
                        </span>
                        <span
                          className={[
                            "block truncate text-[10px]",
                            on ? "text-ocean-200" : "text-ocean-500",
                          ].join(" ")}
                        >
                          {layer.hint}
                        </span>
                      </span>
                      <span
                        className={[
                          "grid size-4 shrink-0 place-items-center rounded-md border",
                          on
                            ? "border-white/30 bg-white/15"
                            : "border-ocean-300",
                        ].join(" ")}
                      >
                        {on ? (
                          <Check aria-hidden="true" className="size-3" />
                        ) : null}
                      </span>
                    </button>
                  </li>
                );
              })}
            </ul>
            <div className="mt-1.5 flex items-center justify-between gap-1 px-1">
              <button
                type="button"
                aria-pressed={showMarkers}
                onClick={() => setShowMarkers((value) => !value)}
                className="text-[10px] font-bold text-ocean-600 hover:text-ocean-900"
              >
                {showMarkers ? "Ocultar pins" : "Mostrar pins"}
              </button>
              <button
                type="button"
                onClick={fitAll}
                className="text-[10px] font-bold text-ocean-600 hover:text-ocean-900"
              >
                Ver tudo
              </button>
            </div>
          </section>
        ) : null}

        <BackendUnavailableBanner />

        {!nearby.locationConsent && !privacyNoticeDismissed && !isPanelExpanded ? (
          <div className="pointer-events-auto rounded-2xl border border-ocean-200 bg-white/95 p-3 shadow-lg backdrop-blur">
            <div className="flex items-start justify-between gap-2">
              <div className="flex items-start gap-2">
                <Navigation
                  aria-hidden="true"
                  className="mt-0.5 size-4 shrink-0 text-ocean-600"
                />
                <div>
                  <p className="text-xs font-bold text-ocean-950">
                    Localização anônima opcional
                  </p>
                  <p className="mt-0.5 text-[11px] leading-snug text-ocean-700">
                    Sua posição não é salva nem rastreada: serve só para listar
                    praias próximas e calcular uma previsão aproximada de
                    ocupação por setor (não é um valor real; 1 amostra a cada
                    15 min).
                  </p>
                </div>
              </div>
              <button
                type="button"
                onClick={() => setPrivacyNoticeDismissed(true)}
                aria-label="Dispensar aviso de localização"
                className="grid size-7 shrink-0 place-items-center rounded-lg text-ocean-500 hover:bg-ocean-50"
              >
                <X aria-hidden="true" className="size-3.5" />
              </button>
            </div>
            <div className="mt-2 flex items-center gap-2">
              <button
                type="button"
                onClick={() => {
                  setPrivacyNoticeDismissed(true);
                  nearby.retry();
                }}
                className="inline-flex min-h-8 items-center gap-1.5 rounded-xl bg-ocean-950 px-3 text-[11px] font-bold text-white transition hover:bg-ocean-900"
              >
                <Navigation aria-hidden="true" className="size-3.5" />
                Permitir localização
              </button>
              <button
                type="button"
                onClick={() => setPrivacyNoticeDismissed(true)}
                className="inline-flex min-h-8 items-center rounded-xl px-2.5 text-[11px] font-bold text-ocean-700 hover:bg-ocean-50"
              >
                Agora não
              </button>
            </div>
          </div>
        ) : null}

        {isPanelExpanded ? (
          <section
            aria-label="Painel de conteúdo flutuante"
            className="pointer-events-auto flex min-h-0 flex-1 flex-col overflow-hidden rounded-2xl border border-ocean-900/10 bg-white/95 shadow-2xl backdrop-blur"
          >
            <div className="flex shrink-0 items-center justify-between border-b border-ocean-100 px-4 py-3">
              <Link
                to="/"
                onClick={() => setSearchOpen(false)}
                className="flex items-center gap-2"
              >
                <img
                  src="/brand/mark-96.png"
                  alt=""
                  aria-hidden="true"
                  className="size-7 rounded-lg"
                />
                <span className="text-sm font-black text-ocean-950">
                  MarAberto
                </span>
              </Link>

              <button
                type="button"
                onClick={handleClosePanel}
                aria-label="Fechar painel e voltar ao mapa"
                className="inline-flex items-center gap-1 rounded-lg px-2 py-1 text-xs font-bold text-ocean-600 hover:bg-ocean-50"
              >
                <span>Minimizar</span>
                <X aria-hidden="true" className="size-4" />
              </button>
            </div>

            <div className="flex-1 overflow-y-auto p-4">
              <Outlet context={outletContext} />
            </div>

            <div className="flex shrink-0 items-center justify-between gap-2 border-t border-ocean-100 bg-sand-50/60 px-4 py-2.5">
              <a
                href="tel:193"
                className="inline-flex min-h-9 flex-1 items-center justify-center gap-1.5 rounded-xl bg-ocean-950 px-3 py-1.5 text-xs font-bold text-white transition hover:bg-ocean-900"
              >
                <Phone aria-hidden="true" className="size-3.5" />
                Ligar 193
              </a>
              {!isSosRoute ? (
                <Link
                  to="/sos"
                  className="inline-flex min-h-9 flex-1 items-center justify-center gap-1.5 rounded-xl bg-coral-600 px-3 py-1.5 text-xs font-bold text-white transition hover:bg-coral-500"
                >
                  <Siren aria-hidden="true" className="size-3.5" />
                  Abrir SOS
                </Link>
              ) : null}
            </div>
          </section>
        ) : null}
      </div>

      <div className="pointer-events-none absolute right-14 top-3 z-20 hidden max-w-sm md:block">
        <div className="pointer-events-auto">
          <InstallPrompt />
        </div>
      </div>

      {/* Canto inferior esquerdo: aviso do 193 e, logo abaixo, a legenda. */}
      <div className="pointer-events-none absolute bottom-3 left-3 z-20 flex max-w-[calc(100vw-4.5rem)] flex-col items-start gap-2">
        <p className="max-w-68 rounded-xl border border-amber-300 bg-amber-50/95 px-3 py-2 text-xs font-semibold text-amber-950 shadow-md backdrop-blur">
          {DEMO_DATA_NOTICE}
        </p>
        <MapLegend className="pointer-events-auto" />
      </div>

      <div className="pointer-events-none absolute inset-0 z-40">
        {selectedBeach ? (
          <BeachSheet
            beach={selectedBeach}
            currentSectorLabel={
              currentSectorId && nearby.position
                ? nearby.position.sectorLabel
                : null
            }
            onClose={clearSelection}
          />
        ) : null}

        {selectedSignal ? (
          <SignalSheet
            signal={selectedSignal}
            onClose={() => setSelectedMarkerId(null)}
          />
        ) : null}

        {selectedStation ? (
          <StationSheet
            station={selectedStation}
            onClose={() => setSelectedMarkerId(null)}
          />
        ) : null}

        {selectedUnmapped ? (
          <UnmappedSignalSheet
            alert={selectedUnmapped}
            onClose={() => setSelectedMarkerId(null)}
          />
        ) : null}

        {selectedRiskZone ? (
          <RiskZoneSheet
            zone={selectedRiskZone}
            onClose={() => setSelectedRiskZoneId(null)}
          />
        ) : null}
      </div>

      {!isSosRoute ? <SosFab /> : null}
    </div>
  );
}
