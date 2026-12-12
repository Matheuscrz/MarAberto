import { useEffect, useState } from "react";
import { Link, useOutletContext, useParams } from "react-router-dom";
import {
  ArrowLeft,
  MapPin,
  MapPinned,
  Phone,
  RefreshCw,
  Siren,
  Waves,
} from "lucide-react";
import { Card, PageHeader } from "@/shared/components/Card";
import { ApiError } from "@/shared/lib/api-client";
import { DEMO_DATA_NOTICE } from "@/shared/lib/notices";
import { beachErrorMessage, fetchBeachDetail } from "@/features/beaches/api/beaches";
import {
  fetchOccupancy,
  type BeachOccupancy,
  type OccupancyLevel,
  type OccupancySource,
  type OccupancyStatus,
} from "@/features/beaches/api/occupancy";
import {
  BEACH_KIND_LABEL,
  sectorLabel,
  type BeachDetail,
} from "@/features/beaches";
import type { BeachesOutletContext } from "@/features/beaches";
import { sanitizeText } from "@/shared/lib/sanitize";
import { NotFoundCard } from "@/shared/components/NotFoundCard";
import { BeachFlagCard } from "@/features/signals";
import { BeachWeatherCard } from "@/features/beaches/components/BeachWeatherCard";

/**
 * Ficha da área de banho importada do KML: tipo, município, setores na ordem do
 * mapeamento e a faixa de ocupação da área e de cada setor.
 *
 * <p>A faixa da área vem pronta do servidor (união das amostras, nunca a soma
 * dos setores). O setor em que a pessoa está vem do contexto do mapa, que já
 * resolveu a posição uma vez.
 */
export function BeachDetailPage() {
  const { beachId } = useParams<{ beachId: string }>();
  const { position, locationConsent, onRetryLocation } =
    useOutletContext<BeachesOutletContext>();
  const [detail, setDetail] = useState<BeachDetail | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [attempt, setAttempt] = useState(0);
  const [occupancy, setOccupancy] = useState<{
    beachId: string;
    current: BeachOccupancy | null;
  } | null>(null);

  useEffect(() => {
    if (!beachId) return;
    let cancelled = false;

    void (async () => {
      try {
        const loaded = await fetchBeachDetail(beachId);
        if (cancelled) return;
        setDetail(loaded);

        // Nunca dispara prompt automático de GPS ao abrir a ficha: a coleta
        // anônima só ocorre após consentimento explícito na UI.
        const current = await fetchOccupancy(beachId).catch(() => null);
        if (!cancelled) setOccupancy({ beachId, current });
      } catch (caught) {
        if (!cancelled) setError(caught);
      }
    })();

    return () => {
      cancelled = true;
    };
  }, [beachId, attempt, locationConsent]);

  if (!beachId) {
    return <NotFoundCard />;
  }

  if (error instanceof ApiError && error.status === 404) {
    return <NotFoundCard />;
  }

  if (error) {
    return (
      <div className="grid gap-3">
        <Link
          to="/praias"
          className="inline-flex w-fit items-center gap-1 text-xs font-bold text-ocean-700 transition hover:text-ocean-900"
        >
          <ArrowLeft aria-hidden="true" className="size-3.5" />
          Voltar para praias
        </Link>
        <Card className="border-dashed bg-ocean-50/40 text-center">
          <p className="text-sm font-bold text-ocean-950">
            Não foi possível abrir a praia
          </p>
          <p className="mt-1 text-xs text-ocean-700">{beachErrorMessage(error)}</p>
          <button
            type="button"
            onClick={() => {
              setError(null);
              setAttempt((value) => value + 1);
            }}
            className="mt-2 inline-flex min-h-9 items-center gap-1.5 rounded-xl border border-ocean-300 bg-white px-3 text-xs font-bold text-ocean-900 hover:bg-ocean-50"
          >
            <RefreshCw aria-hidden="true" className="size-3.5" />
            Tentar de novo
          </button>
        </Card>
      </div>
    );
  }

  if (!detail) {
    return (
      <output className="block py-8 text-center text-sm font-semibold text-ocean-600">
        Carregando a praia
      </output>
    );
  }

  const currentOccupancy = occupancy?.beachId === detail.id ? occupancy.current : null;
  const currentSectorId =
    position?.beachId === detail.id ? position.sectorId : null;

  return (
    <div className="grid gap-3">
      <Link
        to="/praias"
        className="inline-flex w-fit items-center gap-1 text-xs font-bold text-ocean-700 transition hover:text-ocean-900"
      >
        <ArrowLeft aria-hidden="true" className="size-3.5" />
        Voltar para praias
      </Link>

      <PageHeader
        title={sanitizeText(detail.name, 120)}
        subtitle={[detail.municipality, detail.state]
          .filter(Boolean)
          .join(" — ")}
        actions={
          <span className="rounded-full bg-ocean-50 px-2.5 py-1 text-[11px] font-bold text-ocean-700">
            {BEACH_KIND_LABEL[detail.kind]}
          </span>
        }
      />

      <Card>
        <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] text-ocean-600">
          <span className="flex items-center gap-1">
            <MapPin aria-hidden="true" className="size-3.5" />
            {detail.sectorCount === 1
              ? "1 setor mapeado"
              : `${detail.sectorCount} setores mapeados`}
          </span>
          <span className="font-mono">
            {detail.latitude.toFixed(4)}, {detail.longitude.toFixed(4)}
          </span>
        </div>
        <p className="mt-2 text-xs leading-relaxed text-ocean-700">
          Área de banho delimitada pelo mapeamento do CBM. Cada setor é uma
          parte operacional da mesma praia, rio ou barragem.
        </p>

        {currentSectorId && position ? (
          <p className="mt-2 inline-flex items-center gap-1 rounded-full bg-amber-100 px-2.5 py-1 text-[11px] font-bold text-amber-900">
            <MapPinned aria-hidden="true" className="size-3.5" />
            Você está no {sanitizeText(position.sectorLabel, 60)}
          </p>
        ) : null}

        <dl className="mt-3 grid grid-cols-2 gap-2 rounded-xl border border-ocean-200 bg-ocean-50 p-2.5 text-center">
          <div>
            <dt className="text-[11px] font-bold text-ocean-500">
              Previsão de ocupação
            </dt>
            <dd className="text-sm font-semibold text-ocean-950">
              {occupancyLabel(
                currentOccupancy?.status,
                currentOccupancy?.level,
                currentOccupancy?.source,
              )}
            </dd>
          </div>
          <div>
            <dt className="text-[11px] font-bold text-ocean-500">
              Janela
            </dt>
            <dd className="text-sm font-semibold text-ocean-950">
              {currentOccupancy ? `${currentOccupancy.windowMinutes} min` : "—"}
            </dd>
          </div>
        </dl>
        <p className="mt-1.5 text-[11px] leading-snug text-ocean-600">
          Previsão aproximada (não é um valor real de pessoas na praia):
          calculada a partir de amostras anônimas de aparelhos com o app aberto
          em relação à área disponível, nunca pela soma dos setores. Abaixo da
          amostra mínima mostramos "dados insuficientes" para proteger quem está
          na praia.
        </p>

        {!locationConsent ? (
          <div className="mt-2 flex flex-wrap items-center justify-between gap-2 rounded-xl border border-ocean-200 bg-ocean-50/70 px-3 py-2">
            <p className="text-[11px] leading-snug text-ocean-800">
              Ative a localização para contribuir com 1 amostra anônima a cada
              15 min (sem salvar sua posição).
            </p>
            <button
              type="button"
              onClick={onRetryLocation}
              className="inline-flex min-h-8 shrink-0 items-center rounded-lg bg-ocean-950 px-2.5 text-[11px] font-bold text-white transition hover:bg-ocean-900"
            >
              Permitir localização
            </button>
          </div>
        ) : null}

        <Link
          to={`/?praia=${detail.id}`}
          className="mt-3 inline-flex min-h-10 w-full items-center justify-center gap-1.5 rounded-xl bg-ocean-950 px-3 text-xs font-bold text-white transition hover:bg-ocean-900"
        >
          <MapPinned aria-hidden="true" className="size-4" />
          Ver no mapa
        </Link>
      </Card>

      <BeachFlagCard beachId={detail.id} />
      <BeachWeatherCard beachId={detail.id} />

      <section aria-labelledby="setores" className="grid gap-2.5">
        <h2
          id="setores"
          className="flex items-center gap-1.5 text-sm font-semibold text-ocean-950"
        >
          <Waves aria-hidden="true" className="size-4 text-ocean-600" />
          Setores
        </h2>

        {detail.sectors.length === 0 ? (
          <Card className="border-dashed bg-ocean-50/40 text-center">
            <p className="text-xs font-bold text-ocean-950">
              Nenhum setor ativo
            </p>
            <p className="mt-1 text-[11px] text-ocean-700">
              A área inteira vale como um único ponto de referência.
            </p>
          </Card>
        ) : (
          <ul className="grid gap-2.5">
            {detail.sectors.map((sector) => {
              const sectorOccupancy = currentOccupancy?.sectors.find(
                (item) => item.sectorId === sector.id,
              );
              const isCurrent = sector.id === currentSectorId;
              return (
                <li key={sector.id}>
                  <Card className={isCurrent ? "border-amber-300 bg-amber-50/40" : ""}>
                    <div className="flex items-start justify-between gap-2">
                      <div>
                        <h3 className="text-sm font-semibold text-ocean-950">
                          {sanitizeText(sectorLabel(sector), 120)}
                        </h3>
                        <p className="mt-0.5 font-mono text-[11px] text-ocean-500">
                          {sector.latitude.toFixed(4)},{" "}
                          {sector.longitude.toFixed(4)}
                        </p>
                      </div>
                      <div className="flex flex-col items-end gap-1">
                        {isCurrent ? (
                          <span className="rounded-full bg-amber-100 px-2 py-0.5 text-[11px] font-bold text-amber-900">
                            Você está aqui
                          </span>
                        ) : null}
                        <span className="rounded-full bg-ocean-50 px-2 py-0.5 text-[11px] font-bold text-ocean-700">
                          {occupancyLabel(
                            sectorOccupancy?.status,
                            sectorOccupancy?.level,
                            sectorOccupancy?.source,
                          )}
                        </span>
                      </div>
                    </div>
                    <Link
                      to={`/?praia=${detail.id}&setor=${sector.id}`}
                      className="mt-2 inline-flex min-h-8 items-center gap-1 rounded-xl border border-ocean-300 bg-white px-2.5 text-[11px] font-bold text-ocean-900 transition hover:bg-ocean-50"
                    >
                      <MapPinned aria-hidden="true" className="size-3.5" />
                      Ver no mapa
                    </Link>
                  </Card>
                </li>
              );
            })}
          </ul>
        )}
      </section>

      <Card className="border-coral-200 bg-coral-50">
        <h2 className="text-sm font-semibold text-coral-950">
          Emergência nesta praia
        </h2>
        <p className="mt-1 text-[11px] leading-snug text-coral-900">
          Ligue 193 e informe o nome da praia e o ponto de referência mais
          próximo. O SOS envia sua localização para a central, mas não substitui
          o 193.
        </p>
        <div className="mt-2.5 grid grid-cols-2 gap-2">
          <Link
            to="/sos"
            className="inline-flex min-h-10 items-center justify-center gap-1.5 rounded-xl bg-coral-600 px-3 text-xs font-bold text-white transition hover:bg-coral-500"
          >
            <Siren aria-hidden="true" className="size-4" />
            Abrir SOS
          </Link>
          <a
            href="tel:193"
            className="inline-flex min-h-10 items-center justify-center gap-1.5 rounded-xl bg-ocean-950 px-3 text-xs font-bold text-white transition hover:bg-ocean-900"
          >
            <Phone aria-hidden="true" className="size-4" />
            Ligar 193
          </a>
        </div>
      </Card>

      <p className="text-[11px] text-ocean-600">{DEMO_DATA_NOTICE}</p>
    </div>
  );
}

const OCCUPANCY_APP_LABEL: Record<OccupancyLevel, string> = {
  LOW: "Movimento baixo no app",
  MODERATE: "Movimento moderado no app",
  HIGH: "Movimento alto no app",
  EXTREME: "Movimento muito alto no app",
};

const OCCUPANCY_FIELD_LABEL: Record<OccupancyLevel, string> = {
  LOW: "Baixa (observada em campo)",
  MODERATE: "Moderada (observada em campo)",
  HIGH: "Alta (observada em campo)",
  EXTREME: "Muito alta (observada em campo)",
};

function occupancyLabel(
  status: OccupancyStatus | undefined,
  level: OccupancyLevel | null | undefined,
  source?: OccupancySource | null,
): string {
  if (!status) {
    return "—";
  }
  if (status === "INSUFFICIENT" || !level) {
    return "Dados insuficientes";
  }
  return source === "FIELD_OBSERVED"
    ? OCCUPANCY_FIELD_LABEL[level]
    : OCCUPANCY_APP_LABEL[level];
}
