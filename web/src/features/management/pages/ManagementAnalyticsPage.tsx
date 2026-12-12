import { useEffect, useMemo, useState } from "react";
import {
  Activity,
  AlertTriangle,
  BarChart3,
  Flag,
  Flame,
  RefreshCw,
  ShieldAlert,
  Siren,
} from "lucide-react";
import { HeatmapMap } from "@/features/map";
import { fetchBathingAreaOptions } from "@/features/management/api/bathing-areas";
import {
  fetchAnalyticsOverview,
  fetchCoverageGaps,
  fetchFlagsHistory,
  fetchHeatmap,
  fetchOccupancyCurve,
  fetchOccurrencesAnalytics,
  fetchSosResponse,
  type AnalyticsOverview,
  type AnalyticsQueryParams,
  type CoverageGapItem,
  type CoverageGapsAnalytics,
  type FlagsHistoryAnalytics,
  type HeatmapAnalytics,
  type HeatmapLayer,
  type OccupancyCurveAnalytics,
  type OccurrencesAnalytics,
  type SosResponseAnalytics,
} from "@/features/management/api/analytics";
import type { BathingAreaOption } from "@/features/management/types";
import { ApiError } from "@/shared/lib/api-client";

type AnalyticsTab =
  | "overview"
  | "heatmap"
  | "sos"
  | "occurrences"
  | "flags-occupancy";

type RangePreset = 7 | 30 | 90 | 365;

const PRESETS: readonly { readonly days: RangePreset; readonly label: string }[] = [
  { days: 7, label: "7 dias" },
  { days: 30, label: "30 dias" },
  { days: 90, label: "90 dias" },
  { days: 365, label: "1 ano" },
];

const TABS: readonly {
  readonly id: AnalyticsTab;
  readonly label: string;
  readonly icon: typeof BarChart3;
}[] = [
  { id: "overview", label: "Cobertura e resumo", icon: ShieldAlert },
  { id: "heatmap", label: "Mapa de calor", icon: Flame },
  { id: "sos", label: "Resposta SOS", icon: Siren },
  { id: "occurrences", label: "Ocorrências", icon: Activity },
  { id: "flags-occupancy", label: "Bandeiras e lotação", icon: Flag },
];

const HEATMAP_LAYERS: readonly {
  readonly id: HeatmapLayer;
  readonly label: string;
  readonly description: string;
}[] = [
  {
    id: "OCCURRENCES",
    label: "Ocorrências",
    description: "Concentração de atendimentos registrados (filtrável por natureza).",
  },
  {
    id: "SOS_CALLS",
    label: "Chamados SOS",
    description: "Todos os acionamentos reais de SOS no período.",
  },
  {
    id: "SOS_GAPS",
    label: "Gargalos de SOS",
    description: "SOS escalonados ou sem aceite — aponta déficit de guarda-vidas.",
  },
  {
    id: "UNMAPPED_SIGNALS",
    label: "Áreas não mapeadas",
    description: "Sinalizações fora do KML que demandam mapeamento ou posto.",
  },
  {
    id: "RISK_ZONES",
    label: "Zonas de risco",
    description: "Zonas críticas ativas (permanentes ou sazonais) cadastradas.",
  },
];

const NATURE_LABELS: Record<string, string> = {
  DROWNING: "Afogamento",
  RESCUE: "Salvamento",
  FIRST_AID: "Primeiros socorros",
  MISSING_PERSON: "Desaparecido",
  MARINE_ANIMAL: "Animal marinho",
  OTHER: "Outros",
};

const OUTCOME_LABELS: Record<string, string> = {
  RESOLVED: "Resolvida no local",
  REFERRED: "Encaminhada à saúde",
  FALSE_ALARM: "Alarme falso",
  CANCELLED: "Cancelada",
  PENDING: "Em aberto",
};

const ORIGIN_LABELS: Record<string, string> = {
  SOS_CITIZEN: "SOS Cidadão",
  CBM_193: "Central 193",
  FIELD_ATTENDED: "Atendimento em campo",
  EXTERNAL_OTHER: "Outro canal",
};

const FLAG_META: Record<string, { readonly label: string; readonly color: string }> = {
  GREEN: { label: "Verde (baixo risco)", color: "bg-emerald-500" },
  YELLOW: { label: "Amarela (atenção)", color: "bg-amber-400" },
  RED: { label: "Vermelha (perigo)", color: "bg-red-600" },
  PURPLE: { label: "Roxa (animais marinhos)", color: "bg-violet-500" },
  BLACK: { label: "Preta (interditada)", color: "bg-ocean-950" },
};

const OCCUPANCY_LABELS: Record<string, { readonly label: string; readonly color: string }> = {
  INSUFFICIENT_DATA: { label: "Sem dados suficientes", color: "bg-ocean-300" },
  LOW: { label: "Baixa", color: "bg-emerald-500" },
  MODERATE: { label: "Moderada", color: "bg-amber-400" },
  HIGH: { label: "Alta", color: "bg-orange-500" },
  EXTREME: { label: "Lotada", color: "bg-red-600" },
};

const WEEKDAY_LABELS = ["Dom", "Seg", "Ter", "Qua", "Qui", "Sex", "Sáb"];

function formatSeconds(seconds: number | null | undefined): string {
  if (seconds === null || seconds === undefined || Number.isNaN(seconds)) {
    return "—";
  }
  if (seconds < 60) {
    return `${Math.round(seconds)} s`;
  }
  const mins = Math.floor(seconds / 60);
  const rem = Math.round(seconds % 60);
  return rem > 0 ? `${mins}m ${rem}s` : `${mins}m`;
}

function formatShortBucket(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  return new Intl.DateTimeFormat("pt-BR", {
    day: "2-digit",
    month: "2-digit",
  }).format(date);
}

function priorityBadge(level: string): string {
  switch (level) {
    case "CRITICAL":
      return "bg-red-100 text-red-800 border-red-200";
    case "HIGH":
      return "bg-orange-100 text-orange-800 border-orange-200";
    case "MODERATE":
      return "bg-amber-100 text-amber-800 border-amber-200";
    default:
      return "bg-emerald-50 text-emerald-700 border-emerald-200";
  }
}

function priorityLabel(level: string): string {
  switch (level) {
    case "CRITICAL":
      return "Crítica";
    case "HIGH":
      return "Alta";
    case "MODERATE":
      return "Moderada";
    default:
      return "Baixa";
  }
}

function formatRiskZonesHint(activeCount: number, permanentCount: number): string {
  if (activeCount <= 0) return "";
  const permLabel = permanentCount > 0 ? ` (${permanentCount} perm.)` : "";
  return ` · ${activeCount} zona(s) de risco${permLabel}`;
}

function pressureBarColor(pressureIndex: number): string {
  if (pressureIndex >= 65) return "bg-red-600";
  if (pressureIndex >= 35) return "bg-orange-500";
  return "bg-ocean-600";
}

interface TabLoadResult {
  readonly overview?: AnalyticsOverview;
  readonly coverage?: CoverageGapsAnalytics;
  readonly heatmap?: HeatmapAnalytics;
  readonly sosData?: SosResponseAnalytics;
  readonly occData?: OccurrencesAnalytics;
  readonly flagsData?: FlagsHistoryAnalytics;
  readonly occCurve?: OccupancyCurveAnalytics;
}

async function fetchTabPayload(
  activeTab: AnalyticsTab,
  queryParams: AnalyticsQueryParams,
  heatmapLayer: HeatmapLayer,
  heatmapNature: string,
  cellMeters: number,
): Promise<TabLoadResult> {
  switch (activeTab) {
    case "overview": {
      const [overview, coverage] = await Promise.all([
        fetchAnalyticsOverview(queryParams),
        fetchCoverageGaps(queryParams),
      ]);
      return { overview, coverage };
    }
    case "heatmap": {
      const heatmap = await fetchHeatmap(queryParams, {
        layer: heatmapLayer,
        nature:
          heatmapLayer === "OCCURRENCES" && heatmapNature
            ? heatmapNature
            : undefined,
        cellMeters,
      });
      return { heatmap };
    }
    case "sos":
      return { sosData: await fetchSosResponse(queryParams) };
    case "occurrences":
      return { occData: await fetchOccurrencesAnalytics(queryParams) };
    case "flags-occupancy": {
      const [flagsData, occCurve] = await Promise.all([
        fetchFlagsHistory(queryParams),
        fetchOccupancyCurve(queryParams),
      ]);
      return { flagsData, occCurve };
    }
  }
}

/**
 * Painel de Analytics Operacional e Mapas de Calor da Coordenação (Issue #97 / RF16).
 */
export function ManagementAnalyticsPage() {
  const [activeTab, setActiveTab] = useState<AnalyticsTab>("overview");
  const [rangeDays, setRangeDays] = useState<RangePreset>(30);
  const [beachId, setBeachId] = useState<string>("");
  const [beaches, setBeaches] = useState<readonly BathingAreaOption[]>([]);
  const [refreshTick, setRefreshTick] = useState(0);

  // Controles do mapa de calor
  const [heatmapLayer, setHeatmapLayer] = useState<HeatmapLayer>("OCCURRENCES");
  const [heatmapNature, setHeatmapNature] = useState<string>("");
  const [cellMeters, setCellMeters] = useState<number>(150);

  // Dados por aba (carregados sob demanda)
  const [overview, setOverview] = useState<AnalyticsOverview | null>(null);
  const [coverage, setCoverage] = useState<CoverageGapsAnalytics | null>(null);
  const [heatmap, setHeatmap] = useState<HeatmapAnalytics | null>(null);
  const [sosData, setSosData] = useState<SosResponseAnalytics | null>(null);
  const [occData, setOccData] = useState<OccurrencesAnalytics | null>(null);
  const [flagsData, setFlagsData] = useState<FlagsHistoryAnalytics | null>(null);
  const [occCurve, setOccCurve] = useState<OccupancyCurveAnalytics | null>(null);

  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    fetchBathingAreaOptions()
      .then((list) => {
        if (!cancelled) setBeaches(list);
      })
      .catch(() => {
        // Lista de filtro opcional: se falhar, a tela continua operando no escopo geral.
      });
    return () => {
      cancelled = true;
    };
  }, []);

  const queryParams = useMemo<AnalyticsQueryParams>(() => {
    const toDate = new Date();
    const fromDate = new Date(toDate.getTime() - rangeDays * 24 * 60 * 60 * 1000);
    return {
      from: fromDate.toISOString(),
      to: toDate.toISOString(),
      beachId: beachId || undefined,
      tz: Intl.DateTimeFormat().resolvedOptions().timeZone || "America/Sao_Paulo",
    };
    // refreshTick força recálculo da janela [from, to] ao clicar em Atualizar.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [rangeDays, beachId, refreshTick]);

  useEffect(() => {
    let cancelled = false;
    const run = async () => {
      try {
        const result = await fetchTabPayload(
          activeTab,
          queryParams,
          heatmapLayer,
          heatmapNature,
          cellMeters,
        );
        if (cancelled) return;
        if (result.overview !== undefined) setOverview(result.overview);
        if (result.coverage !== undefined) setCoverage(result.coverage);
        if (result.heatmap !== undefined) setHeatmap(result.heatmap);
        if (result.sosData !== undefined) setSosData(result.sosData);
        if (result.occData !== undefined) setOccData(result.occData);
        if (result.flagsData !== undefined) setFlagsData(result.flagsData);
        if (result.occCurve !== undefined) setOccCurve(result.occCurve);
        setError(null);
      } catch (err) {
        if (!cancelled) {
          setError(
            err instanceof ApiError
              ? err.message
              : "Não foi possível carregar os indicadores analíticos.",
          );
        }
      } finally {
        if (!cancelled) {
          setLoading(false);
        }
      }
    };

    const startId = window.setTimeout(() => {
      if (!cancelled) setLoading(true);
      void run();
    }, 0);

    return () => {
      cancelled = true;
      window.clearTimeout(startId);
    };
  }, [activeTab, queryParams, heatmapLayer, heatmapNature, cellMeters]);

  return (
    <div className="space-y-6">
      <header className="flex flex-col gap-4 rounded-2xl border border-ocean-200 bg-white p-5 shadow-xs lg:flex-row lg:items-end lg:justify-between">
        <div>
          <div className="flex items-center gap-2 text-xs font-semibold text-ocean-700">
            <BarChart3 className="h-4 w-4" />
            Inteligência operacional
          </div>
          <h1 className="mt-1 text-2xl font-semibold text-ocean-950">
            Analytics de cobertura, ocorrências e mapas de calor
          </h1>
          <p className="mt-1 text-sm text-ocean-700">
            Identifique praias com déficit de guarda-vidas, gargalos de resposta SOS,
            padrões de bandeira e curvas de lotação.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <fieldset className="inline-flex rounded-lg border border-ocean-200 bg-ocean-50 p-0.5">
            <legend className="sr-only">Período de análise</legend>
            {PRESETS.map((preset) => (
              <button
                key={preset.days}
                type="button"
                onClick={() => setRangeDays(preset.days)}
                className={`rounded-md px-3 py-1.5 text-xs font-medium transition ${
                  rangeDays === preset.days
                    ? "bg-ocean-700 text-white shadow-xs"
                    : "text-ocean-800 hover:bg-white"
                }`}
              >
                {preset.label}
              </button>
            ))}
          </fieldset>

          <select
            aria-label="Filtrar por área de banho"
            value={beachId}
            onChange={(e) => setBeachId(e.target.value)}
            className="rounded-lg border border-ocean-200 bg-white px-3 py-1.5 text-xs font-medium text-ocean-800 focus:border-ocean-600 focus:outline-none"
          >
            <option value="">Todas as áreas do escopo</option>
            {beaches.map((b) => (
              <option key={b.id} value={b.id}>
                {b.name} ({b.municipality})
              </option>
            ))}
          </select>

          <button
            type="button"
            onClick={() => setRefreshTick((t) => t + 1)}
            disabled={loading}
            className="inline-flex items-center gap-1.5 rounded-lg border border-ocean-200 bg-white px-3 py-1.5 text-xs font-medium text-ocean-800 hover:bg-ocean-50 disabled:opacity-50"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
            Atualizar
          </button>
        </div>
      </header>

      <nav
        aria-label="Seções de analytics"
        className="flex flex-wrap gap-2 border-b border-ocean-200 pb-2"
      >
        {TABS.map((tab) => {
          const Icon = tab.icon;
          const active = activeTab === tab.id;
          return (
            <button
              key={tab.id}
              type="button"
              onClick={() => setActiveTab(tab.id)}
              className={`inline-flex items-center gap-2 rounded-lg px-3.5 py-2 text-sm font-medium transition ${
                active
                  ? "bg-ocean-700 text-white shadow-xs"
                  : "bg-white text-ocean-800 hover:bg-ocean-100"
              }`}
            >
              <Icon className="h-4 w-4" />
              {tab.label}
            </button>
          );
        })}
      </nav>

      {error && (
        <div
          role="alert"
          className="flex items-center gap-2 rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-800"
        >
          <AlertTriangle className="h-4 w-4 shrink-0" />
          <span>{error}</span>
        </div>
      )}

      {activeTab === "overview" && (
        <OverviewSection overview={overview} coverage={coverage} loading={loading} />
      )}

      {activeTab === "heatmap" && (
        <section className="space-y-4 rounded-2xl border border-ocean-200 bg-white p-5 shadow-xs">
          <div className="flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
            <div className="flex flex-wrap gap-2">
              {HEATMAP_LAYERS.map((layer) => (
                <button
                  key={layer.id}
                  type="button"
                  onClick={() => setHeatmapLayer(layer.id)}
                  className={`rounded-lg border px-3 py-1.5 text-xs font-medium transition ${
                    heatmapLayer === layer.id
                      ? "border-ocean-700 bg-ocean-50 text-ocean-900"
                      : "border-ocean-200 bg-white text-ocean-800 hover:bg-ocean-50"
                  }`}
                >
                  {layer.label}
                </button>
              ))}
            </div>

            <div className="flex flex-wrap items-center gap-2">
              {heatmapLayer === "OCCURRENCES" && (
                <select
                  aria-label="Filtrar natureza no mapa de calor"
                  value={heatmapNature}
                  onChange={(e) => setHeatmapNature(e.target.value)}
                  className="rounded-lg border border-ocean-200 bg-white px-3 py-1.5 text-xs text-ocean-800"
                >
                  <option value="">Todas as naturezas</option>
                  {Object.entries(NATURE_LABELS).map(([key, label]) => (
                    <option key={key} value={key}>
                      {label}
                    </option>
                  ))}
                </select>
              )}

              <select
                aria-label="Resolução da grade em metros"
                value={cellMeters}
                onChange={(e) => setCellMeters(Number(e.target.value))}
                className="rounded-lg border border-ocean-200 bg-white px-3 py-1.5 text-xs text-ocean-800"
              >
                <option value={100}>Grade 100 m</option>
                <option value={150}>Grade 150 m (padrão)</option>
                <option value={300}>Grade 300 m</option>
                <option value={500}>Grade 500 m</option>
              </select>
            </div>
          </div>

          <p className="text-xs text-ocean-700">
            {HEATMAP_LAYERS.find((l) => l.id === heatmapLayer)?.description} Dados agregados
            em grade espacial (RF16) — nunca coordenadas individuais de cidadãos.
          </p>

          <HeatmapMap
            cells={heatmap?.cells ?? []}
            cellMeters={heatmap?.cellMeters ?? cellMeters}
          />

          <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-ocean-700">
            <span>
              Total de eventos geolocalizados:{" "}
              <strong className="text-ocean-950">{heatmap?.totalEvents ?? 0}</strong> em{" "}
              <strong className="text-ocean-950">{heatmap?.cells.length ?? 0}</strong> células
            </span>
            <span>
              Pico por célula:{" "}
              <strong className="text-ocean-950">{heatmap?.maxCellCount ?? 0}</strong> evento(s)
            </span>
          </div>
        </section>
      )}

      {activeTab === "sos" && <SosSection data={sosData} loading={loading} />}

      {activeTab === "occurrences" && <OccurrencesSection data={occData} loading={loading} />}

      {activeTab === "flags-occupancy" && (
        <FlagsOccupancySection flags={flagsData} occupancy={occCurve} loading={loading} />
      )}
    </div>
  );
}

interface KpiData {
  readonly label: string;
  readonly value: string;
  readonly hint?: string;
  readonly tone?: "default" | "warn" | "danger";
}

function kpiTone(tone: KpiData["tone"]): string {
  if (tone === "danger") return "text-coral-700";
  if (tone === "warn") return "text-sand-700";
  return "text-ocean-950";
}

/**
 * Métricas do período com uma figura principal e a lista de apoio.
 *
 * <p>Quatro cartões iguais lado a lado leem como modelo genérico e dão o mesmo
 * peso a tudo. Aqui a leitura tem um foco — o número que a coordenação olha
 * primeiro — e os demais viram uma lista de instrumento, alinhada à direita.
 */
function KpiBoard({
  primary,
  secondary,
}: {
  readonly primary: KpiData;
  readonly secondary: readonly KpiData[];
}) {
  return (
    <div className="grid gap-4 lg:grid-cols-3">
      <div className="rounded-xl border border-ocean-200 bg-white p-5 lg:col-span-2">
        <div className="text-xs font-medium text-ocean-700">{primary.label}</div>
        <div
          className={`mt-2 font-mono text-4xl font-medium tabular-nums ${kpiTone(primary.tone)}`}
        >
          {primary.value}
        </div>
        {primary.hint && (
          <div className="mt-2 text-xs tabular-nums text-ocean-600">
            {primary.hint}
          </div>
        )}
      </div>

      <dl className="divide-y divide-ocean-100 rounded-xl border border-ocean-200 bg-white px-5">
        {secondary.map((item) => (
          <div
            key={item.label}
            className="flex items-baseline justify-between gap-3 py-3"
          >
            <div className="min-w-0">
              <dt className="text-xs font-medium text-ocean-700">{item.label}</dt>
              {item.hint && (
                <dd className="mt-0.5 truncate text-[11px] tabular-nums text-ocean-600">
                  {item.hint}
                </dd>
              )}
            </div>
            <dd
              className={`shrink-0 font-mono text-lg font-medium tabular-nums ${kpiTone(item.tone)}`}
            >
              {item.value}
            </dd>
          </div>
        ))}
      </dl>
    </div>
  );
}

function OverviewSection({
  overview,
  coverage,
  loading,
}: {
  readonly overview: AnalyticsOverview | null;
  readonly coverage: CoverageGapsAnalytics | null;
  readonly loading: boolean;
}) {
  if (loading && !overview) {
    return <LoadingPlaceholder />;
  }
  if (!overview) return null;

  return (
    <div className="space-y-6">
      <KpiBoard
        primary={{
          label: "Tempo médio de ACK (SOS)",
          value: formatSeconds(overview.avgSosAckSeconds),
          hint: `P90 ${formatSeconds(overview.p90SosAckSeconds)} · ${overview.totalSosCalls} chamados no período`,
          tone: (overview.avgSosAckSeconds ?? 0) > 60 ? "warn" : "default",
        }}
        secondary={[
          {
            label: "Gargalos de SOS",
            value: String(overview.unackedSosCalls + overview.escalatedSosCalls),
            hint: `${overview.unackedSosCalls} sem aceite · ${overview.escalatedSosCalls} escalonados`,
            tone: overview.unackedSosCalls > 0 ? "danger" : "default",
          },
          {
            label: "Ocorrências no período",
            value: String(overview.totalOccurrences),
            hint: `${overview.severeOccurrences} graves · ${overview.ciospPendingOccurrences} CIOSP pendentes`,
            tone: overview.severeOccurrences > 0 ? "warn" : "default",
          },
          {
            label: "Horas de plantão",
            value: `${overview.totalShiftHours.toFixed(1)} h`,
            hint: `${overview.activeLifeguardsNow} em campo agora · ${overview.activeRiskZonesCount} zona(s) de risco · ${overview.unmappedSignalsCount} não mapeadas`,
          },
        ]}
      />

      <section className="rounded-2xl border border-ocean-200 bg-white p-5 shadow-xs">
        <div className="mb-4 flex flex-col gap-1 sm:flex-row sm:items-center sm:justify-between">
          <div>
            <h2 className="text-base font-semibold text-ocean-950">
              Déficit de cobertura por área de banho
            </h2>
            <p className="text-xs text-ocean-700">
              A coluna <strong>Pressão (0–100)</strong> combina déficit de horas de plantão,
              ocorrências graves, gargalos de SOS, lentidão no ACK e zonas de risco ativas
              (permanentes/semipermanentes) para indicar onde alocar reforço.
            </p>
          </div>
          {coverage && (
            <span className="text-xs font-medium text-ocean-600">
              {coverage.beaches.length} área(s) analisada(s)
            </span>
          )}
        </div>

        <CoverageTable items={coverage?.beaches ?? overview.topPressureBeaches} />
      </section>

      <div className="grid gap-4 lg:grid-cols-2">
        <section className="rounded-2xl border border-ocean-200 bg-white p-5 shadow-xs">
          <h2 className="text-base font-semibold text-ocean-950">
            Praias e setores com mais ocorrências
          </h2>
          <p className="mt-0.5 text-xs text-ocean-700">
            Pontos exatos de maior demanda para priorizar posicionamento de postos e rondas.
          </p>
          {overview.topSectorHotspots.length === 0 ? (
            <p className="mt-4 text-xs text-ocean-600">
              Nenhuma ocorrência registrada no período selecionado.
            </p>
          ) : (
            <ul className="mt-4 divide-y divide-ocean-100 text-xs">
              {overview.topSectorHotspots.map((spot) => (
                <li
                  key={`${spot.beachId ?? "none"}-${spot.sectorId ?? spot.sectorName}`}
                  className="flex items-center justify-between gap-3 py-2.5"
                >
                  <div>
                    <div className="font-semibold text-ocean-950">
                      {spot.beachName} · {spot.sectorName}
                    </div>
                    <div className="text-[11px] text-ocean-600">
                      {spot.severeCount} grave(s) · {spot.sosOriginCount} via SOS
                    </div>
                  </div>
                  <span className="rounded-full bg-ocean-50 px-2.5 py-1 font-bold text-ocean-800">
                    {spot.occurrencesCount} ocorr.
                  </span>
                </li>
              ))}
            </ul>
          )}
        </section>

        <section className="rounded-2xl border border-ocean-200 bg-white p-5 shadow-xs">
          <h2 className="text-base font-semibold text-ocean-950">
            Praias com mais sinalizações de risco
          </h2>
          <p className="mt-0.5 text-xs text-ocean-700">
            Áreas com maior tempo em bandeira Vermelha, Roxa ou Preta e maior volume de trocas.
          </p>
          {overview.topFlagHotspots.length === 0 ? (
            <p className="mt-4 text-xs text-ocean-600">
              Nenhuma sinalização registrada no período selecionado.
            </p>
          ) : (
            <ul className="mt-4 divide-y divide-ocean-100 text-xs">
              {overview.topFlagHotspots.map((spot) => (
                <li
                  key={spot.beachId}
                  className="flex items-center justify-between gap-3 py-2.5"
                >
                  <div>
                    <div className="font-semibold text-ocean-950">{spot.beachName}</div>
                    <div className="text-[11px] text-ocean-600">
                      {spot.updatesCount} lançamento(s) · {spot.totalHours.toFixed(1)} h totais
                    </div>
                  </div>
                  <span className="rounded-full bg-red-50 px-2.5 py-1 font-bold text-red-800">
                    {spot.highRiskHours.toFixed(1)} h risco
                  </span>
                </li>
              ))}
            </ul>
          )}
        </section>
      </div>
    </div>
  );
}

function CoverageTable({ items }: { readonly items: readonly CoverageGapItem[] }) {
  if (items.length === 0) {
    return (
      <p className="py-6 text-center text-sm text-ocean-600">
        Nenhuma área de banho ativa encontrada no escopo selecionado.
      </p>
    );
  }

  return (
    <div className="overflow-x-auto">
      <table className="min-w-full divide-y divide-ocean-200 text-left text-xs">
        <thead className="bg-ocean-50 text-ocean-700">
          <tr>
            <th className="px-3 py-2.5 font-semibold">Área de banho</th>
            <th className="px-3 py-2.5 font-semibold">Prioridade</th>
            <th
              className="px-3 py-2.5 font-semibold text-right"
              title="Índice de 0 a 100: déficit de plantão + gravidade das ocorrências + gargalos/lentidão de SOS"
            >
              Pressão (0–100)
            </th>
            <th className="px-3 py-2.5 font-semibold text-right">Horas plantão</th>
            <th className="px-3 py-2.5 font-semibold text-right">Efetivo agora</th>
            <th className="px-3 py-2.5 font-semibold text-right">Ocorrências (graves)</th>
            <th className="px-3 py-2.5 font-semibold text-right">SOS gargalos</th>
            <th className="px-3 py-2.5 font-semibold text-right">ACK médio</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-ocean-100 text-ocean-900">
          {items.map((item) => (
            <tr key={item.beachId} className="hover:bg-ocean-50/70">
              <td className="px-3 py-2.5">
                <div className="font-medium text-ocean-950">{item.beachName}</div>
                <div className="text-[11px] text-ocean-600">
                  {item.municipality} · {item.activePostsCount} posto(s)
                  {formatRiskZonesHint(item.activeRiskZonesCount, item.permanentRiskZonesCount)}
                </div>
              </td>
              <td className="px-3 py-2.5">
                <span
                  className={`inline-flex rounded-md border px-2 py-0.5 text-[11px] font-medium ${priorityBadge(item.priorityLevel)}`}
                >
                  {priorityLabel(item.priorityLevel)}
                </span>
              </td>
              <td className="px-3 py-2.5 text-right">
                <div className="inline-flex items-center gap-2">
                  <div className="h-1.5 w-14 overflow-hidden rounded-sm bg-ocean-200">
                    <div
                      className={`h-full rounded-sm ${pressureBarColor(item.pressureIndex)}`}
                      style={{ width: `${Math.min(100, item.pressureIndex)}%` }}
                    />
                  </div>
                  <span className="w-6 font-mono text-[11px] tabular-nums text-ocean-800">
                    {item.pressureIndex.toFixed(0)}
                  </span>
                </div>
              </td>
              <td className="px-3 py-2.5 text-right">{item.shiftHours.toFixed(1)} h</td>
              <td className="px-3 py-2.5 text-right">{item.activeLifeguardsNow}</td>
              <td className="px-3 py-2.5 text-right">
                <span className="font-medium">{item.occurrencesCount}</span>{" "}
                <span className="text-ocean-600">({item.severeOccurrencesCount})</span>
              </td>
              <td className="px-3 py-2.5 text-right">
                <span
                  className={
                    item.sosEscalatedOrUnackedCount > 0
                      ? "font-semibold text-red-700"
                      : "text-ocean-700"
                  }
                >
                  {item.sosEscalatedOrUnackedCount}
                </span>
              </td>
              <td className="px-3 py-2.5 text-right">
                {formatSeconds(item.avgSosAckSeconds)}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function SosSection({
  data,
  loading,
}: {
  readonly data: SosResponseAnalytics | null;
  readonly loading: boolean;
}) {
  if (loading && !data) return <LoadingPlaceholder />;
  if (!data) return null;

  const { summary } = data;

  return (
    <div className="space-y-6">
      <KpiBoard
        primary={{
          label: "Taxa de aceite (ACK)",
          value: `${summary.ackRatePercent.toFixed(1)}%`,
          hint: `${summary.ackedCalls} de ${summary.totalCalls} chamados aceitos · escalonamento ${summary.escalationRatePercent.toFixed(1)}%`,
          tone: summary.ackRatePercent < 80 ? "warn" : "default",
        }}
        secondary={[
          {
            label: "Tempo médio / mediana (P50)",
            value: formatSeconds(summary.avgAckSeconds),
            hint: `P50 ${formatSeconds(summary.p50AckSeconds)}`,
          },
          {
            label: "Cauda de resposta (P90)",
            value: formatSeconds(summary.p90AckSeconds),
            hint: `P95 ${formatSeconds(summary.p95AckSeconds)}`,
            tone: (summary.p90AckSeconds ?? 0) > 90 ? "warn" : "default",
          },
          {
            label: "Tempo médio de atendimento",
            value: formatSeconds(summary.avgResolutionSeconds),
            hint: `Ciclo total ${formatSeconds(summary.avgTotalSeconds)}`,
          },
        ]}
      />

      <section className="rounded-2xl border border-ocean-200 bg-white p-5 shadow-xs">
        <h2 className="text-base font-semibold text-ocean-950">
          Evolução temporal de chamados SOS
        </h2>
        {data.series.length === 0 ? (
          <p className="py-6 text-sm text-ocean-600">Sem chamados SOS no período.</p>
        ) : (
          <BarChart
            ariaLabel="Chamados SOS por intervalo"
            highlightKey={
              data.series.reduce((top, point) =>
                point.totalCalls > top.totalCalls ? point : top,
              ).bucket
            }
            points={data.series.map((point) => ({
              key: point.bucket,
              label: formatShortBucket(point.bucket),
              value: point.totalCalls,
              title: `${formatShortBucket(point.bucket)}: ${point.totalCalls} SOS · ACK médio ${formatSeconds(point.avgAckSeconds)}`,
            }))}
          />
        )}
      </section>

      <section className="rounded-2xl border border-ocean-200 bg-white p-5 shadow-xs">
        <h2 className="mb-3 text-base font-semibold text-ocean-950">
          Resposta SOS por área de banho
        </h2>
        <div className="overflow-x-auto">
          <table className="min-w-full divide-y divide-ocean-200 text-left text-xs">
            <thead className="bg-ocean-50 text-ocean-700">
              <tr>
                <th className="px-3 py-2 font-semibold">Área</th>
                <th className="px-3 py-2 font-semibold text-right">Total</th>
                <th className="px-3 py-2 font-semibold text-right">Aceitos</th>
                <th className="px-3 py-2 font-semibold text-right">Sem aceite</th>
                <th className="px-3 py-2 font-semibold text-right">Escalonados</th>
                <th className="px-3 py-2 font-semibold text-right">ACK médio</th>
                <th className="px-3 py-2 font-semibold text-right">P90 ACK</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-ocean-100">
              {data.byBeach.map((row) => (
                <tr key={row.beachId ?? row.beachName}>
                  <td className="px-3 py-2 font-medium text-ocean-950">{row.beachName}</td>
                  <td className="px-3 py-2 text-right">{row.totalCalls}</td>
                  <td className="px-3 py-2 text-right">{row.ackedCalls}</td>
                  <td className="px-3 py-2 text-right text-red-700">{row.unackedCalls}</td>
                  <td className="px-3 py-2 text-right text-amber-700">{row.escalatedCalls}</td>
                  <td className="px-3 py-2 text-right">{formatSeconds(row.avgAckSeconds)}</td>
                  <td className="px-3 py-2 text-right">{formatSeconds(row.p90AckSeconds)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}

function OccurrencesSection({
  data,
  loading,
}: {
  readonly data: OccurrencesAnalytics | null;
  readonly loading: boolean;
}) {
  if (loading && !data) return <LoadingPlaceholder />;
  if (!data) return null;

  return (
    <div className="space-y-6">
      <div className="grid gap-4 lg:grid-cols-3">
        <CategoryBreakdownCard
          title="Por natureza"
          items={data.byNature}
          labels={NATURE_LABELS}
          barColor="bg-ocean-600"
        />
        <CategoryBreakdownCard
          title="Por desfecho"
          items={data.byOutcome}
          labels={OUTCOME_LABELS}
          barColor="bg-emerald-600"
        />
        <CategoryBreakdownCard
          title="Por origem"
          items={data.byOrigin}
          labels={ORIGIN_LABELS}
          barColor="bg-ocean-600"
        />
      </div>

      <section className="rounded-2xl border border-ocean-200 bg-white p-5 shadow-xs">
        <h2 className="mb-3 text-base font-semibold text-ocean-950">
          Ocorrências por área e setor
        </h2>
        <div className="overflow-x-auto">
          <table className="min-w-full divide-y divide-ocean-200 text-left text-xs">
            <thead className="bg-ocean-50 text-ocean-700">
              <tr>
                <th className="px-3 py-2 font-semibold">Área</th>
                <th className="px-3 py-2 font-semibold">Setor</th>
                <th className="px-3 py-2 font-semibold text-right">Total</th>
                <th className="px-3 py-2 font-semibold text-right">Graves</th>
                <th className="px-3 py-2 font-semibold text-right">Origem SOS</th>
                <th className="px-3 py-2 font-semibold text-right">CIOSP pendente</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-ocean-100">
              {data.byBeach.map((row) => (
                <tr key={`${row.beachId ?? "none"}-${row.sectorId ?? "all"}`}>
                  <td className="px-3 py-2 font-medium text-ocean-950">{row.beachName}</td>
                  <td className="px-3 py-2 text-ocean-700">{row.sectorName ?? "Geral"}</td>
                  <td className="px-3 py-2 text-right font-semibold">{row.total}</td>
                  <td className="px-3 py-2 text-right text-red-700">{row.severeCount}</td>
                  <td className="px-3 py-2 text-right">{row.sosOriginCount}</td>
                  <td className="px-3 py-2 text-right text-amber-700">
                    {row.ciospPendingCount}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}

function CategoryBreakdownCard({
  title,
  items,
  labels,
  barColor,
}: {
  readonly title: string;
  readonly items: readonly { readonly key: string; readonly count: number; readonly sharePercent: number }[];
  readonly labels: Record<string, string>;
  readonly barColor: string;
}) {
  return (
    <section className="rounded-2xl border border-ocean-200 bg-white p-5 shadow-xs">
      <h2 className="text-sm font-semibold text-ocean-950">{title}</h2>
      {items.length === 0 ? (
        <p className="mt-4 text-xs text-ocean-600">Sem registros no período.</p>
      ) : (
        <ul className="mt-4 space-y-3">
          {items.map((item) => (
            <li key={item.key} className="space-y-1.5">
              <div className="flex items-baseline justify-between gap-3 text-xs">
                <span className="font-medium text-ocean-800">
                  {labels[item.key] ?? item.key}
                </span>
                <span className="font-mono text-[11px] tabular-nums text-ocean-700">
                  {item.count} · {item.sharePercent.toFixed(1)}%
                </span>
              </div>
              <div className="h-1.5 w-full overflow-hidden rounded-sm bg-ocean-100">
                <div
                  className={`h-full rounded-sm ${barColor}`}
                  style={{ width: `${Math.min(100, item.sharePercent)}%` }}
                />
              </div>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}

function FlagsOccupancySection({
  flags,
  occupancy,
  loading,
}: {
  readonly flags: FlagsHistoryAnalytics | null;
  readonly occupancy: OccupancyCurveAnalytics | null;
  readonly loading: boolean;
}) {
  if (loading && !flags && !occupancy) return <LoadingPlaceholder />;

  return (
    <div className="space-y-6">
      <section className="rounded-2xl border border-ocean-200 bg-white p-5 shadow-xs">
        <div className="mb-4 flex items-center justify-between">
          <div>
            <h2 className="text-base font-semibold text-ocean-950">
              Histórico de bandeiras
            </h2>
            <p className="text-xs text-ocean-700">
              Tempo acumulado de sinalização vigente por cor ({flags?.totalTrackedHours.toFixed(1) ?? 0} h totais).
            </p>
          </div>
        </div>

        {flags && flags.byFlag.length > 0 ? (
          <div className="space-y-3">
            {flags.byFlag.map((item) => {
              const meta = FLAG_META[item.flag] ?? { label: item.flag, color: "bg-ocean-600" };
              return (
                <div key={item.flag} className="space-y-1.5">
                  <div className="flex items-baseline justify-between gap-3 text-xs">
                    <span className="font-medium text-ocean-900">{meta.label}</span>
                    <span className="font-mono text-[11px] tabular-nums text-ocean-700">
                      {item.hours.toFixed(1)} h · {item.sharePercent.toFixed(1)}% ·{" "}
                      {item.updatesCount} lançamento(s)
                    </span>
                  </div>
                  <div className="h-1.5 w-full overflow-hidden rounded-sm bg-ocean-100">
                    <div
                      className={`h-full rounded-sm ${meta.color}`}
                      style={{ width: `${Math.min(100, item.sharePercent)}%` }}
                    />
                  </div>
                </div>
              );
            })}
          </div>
        ) : (
          <p className="text-xs text-ocean-600">Sem bandeiras registradas no período.</p>
        )}
      </section>

      <div className="grid gap-4 lg:grid-cols-2">
        <section className="rounded-2xl border border-ocean-200 bg-white p-5 shadow-xs">
          <h2 className="text-base font-semibold text-ocean-950">
            Perfil de lotação por hora do dia
          </h2>
          <p className="mt-0.5 text-xs text-ocean-700">
            Horários de maior concentração para dimensionar a escala de guarda-vidas.
          </p>
          {occupancy && occupancy.byHourOfDay.length > 0 ? (
            <BarChart
              ariaLabel="Lotação média por hora do dia"
              height={120}
              highlightKey={String(
                occupancy.byHourOfDay.reduce((peak, hour) =>
                  hour.avgScore > peak.avgScore ? hour : peak,
                ).hourOfDay,
              )}
              points={occupancy.byHourOfDay.map((hour) => {
                const meta =
                  OCCUPANCY_LABELS[hour.dominantLevel] ?? OCCUPANCY_LABELS.LOW;
                return {
                  key: String(hour.hourOfDay),
                  label: String(hour.hourOfDay).padStart(2, "0"),
                  value: hour.avgScore,
                  title: `${String(hour.hourOfDay).padStart(2, "0")}h: ${meta.label} (${hour.observations} obs.)`,
                };
              })}
            />
          ) : (
            <p className="mt-4 text-xs text-ocean-600">
              Aguardando consolidação do rollup horário anônimo de ocupação.
            </p>
          )}
        </section>

        <section className="rounded-2xl border border-ocean-200 bg-white p-5 shadow-xs">
          <h2 className="text-base font-semibold text-ocean-950">
            Perfil de lotação por dia da semana
          </h2>
          <p className="mt-0.5 text-xs text-ocean-700">
            Dias com maior demanda de banhistas no período analisado.
          </p>
          {occupancy && occupancy.byDayOfWeek.length > 0 ? (
            <div className="mt-4 space-y-2.5">
              {occupancy.byDayOfWeek.map((d) => {
                const pct = Math.min(100, (d.avgScore / 4) * 100);
                const meta = OCCUPANCY_LABELS[d.dominantLevel] ?? OCCUPANCY_LABELS.LOW;
                return (
                  <div
                    key={d.dayOfWeek}
                    className="grid grid-cols-[2.25rem_1fr_4.5rem] items-center gap-3 text-xs"
                  >
                    <span className="font-medium text-ocean-800">
                      {WEEKDAY_LABELS[d.dayOfWeek] ?? d.dayOfWeek}
                    </span>
                    <div className="h-1.5 overflow-hidden rounded-sm bg-ocean-100">
                      <div
                        className={`h-full rounded-sm ${meta.color}`}
                        style={{ width: `${pct}%` }}
                      />
                    </div>
                    <span className="text-right font-mono text-[11px] tabular-nums text-ocean-700">
                      {meta.label}
                    </span>
                  </div>
                );
              })}
            </div>
          ) : (
            <p className="mt-4 text-xs text-ocean-600">
              Sem dados de lotação consolidados no período.
            </p>
          )}
        </section>
      </div>
    </div>
  );
}

interface BarPoint {
  readonly key: string;
  readonly label: string;
  readonly value: number;
  readonly title: string;
}

function niceTicks(max: number): number[] {
  const safeMax = Math.max(1, max);
  const rough = safeMax / 4;
  const magnitude = 10 ** Math.floor(Math.log10(rough));
  const step =
    [1, 2, 5, 10].map((m) => m * magnitude).find((s) => s >= rough) ??
    10 * magnitude;
  const top = Math.ceil(safeMax / step) * step;
  const ticks: number[] = [];
  for (let value = 0; value <= top + step / 2; value += step) {
    ticks.push(Number(value.toFixed(2)));
  }
  return ticks;
}

/**
 * Série de barras com grade e rótulos em mono.
 *
 * <p>A barra do pico é a única com o azul cheio; o resto fica em neutro para a
 * leitura ter um foco. A grade marca a escala para comparar alturas sem
 * precisar do número em cada barra.
 */
function BarChart({
  points,
  highlightKey,
  ariaLabel,
  height = 132,
}: {
  readonly points: readonly BarPoint[];
  readonly highlightKey?: string;
  readonly ariaLabel: string;
  readonly height?: number;
}) {
  const ticks = niceTicks(Math.max(...points.map((point) => point.value)));
  const top = ticks[ticks.length - 1] ?? 1;
  const tickFormat = (value: number) =>
    Number.isInteger(value) ? String(value) : value.toFixed(1);

  return (
    <div className="mt-4 flex gap-3">
      <div
        aria-hidden="true"
        className="flex w-7 shrink-0 flex-col justify-between text-right font-mono text-[11px] leading-none text-ocean-500"
        style={{ height }}
      >
        {[...ticks].reverse().map((tick) => (
          <span key={tick}>{tickFormat(tick)}</span>
        ))}
      </div>

      <div className="min-w-0 flex-1 overflow-x-auto">
        <div className="min-w-[26rem]" role="img" aria-label={ariaLabel}>
          <div className="relative" style={{ height }}>
            {ticks.map((tick) => (
              <div
                key={tick}
                className="absolute inset-x-0 border-t border-ocean-900/10"
                style={{ bottom: `${(tick / top) * 100}%` }}
              />
            ))}
            <div className="absolute inset-0 flex items-end gap-1">
              {points.map((point) => {
                const active = point.key === highlightKey;
                return (
                  <div
                    key={point.key}
                    title={point.title}
                    className="flex h-full min-w-0 flex-1 items-end justify-center"
                  >
                    <div
                      className={`w-full max-w-[26px] rounded-t-sm transition-colors ${
                        active
                          ? "bg-ocean-700"
                          : "bg-ocean-200 hover:bg-ocean-400"
                      }`}
                      style={{
                        height: `${Math.max(1.5, (point.value / top) * 100)}%`,
                      }}
                    />
                  </div>
                );
              })}
            </div>
          </div>

          <div className="mt-1.5 flex gap-1">
            {points.map((point) => (
              <span
                key={point.key}
                className={`min-w-0 flex-1 truncate text-center font-mono text-[11px] ${
                  point.key === highlightKey ? "text-ocean-800" : "text-ocean-500"
                }`}
              >
                {point.label}
              </span>
            ))}
          </div>
        </div>
      </div>
    </div>
  );
}

function LoadingPlaceholder() {
  return (
    <div className="rounded-2xl border border-ocean-200 bg-white p-10 text-center text-sm text-ocean-600">
      Carregando indicadores operacionais…
    </div>
  );
}
