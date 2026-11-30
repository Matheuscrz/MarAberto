import { useMemo, useState } from "react";
import { useOutletContext } from "react-router-dom";
import { Navigation, RefreshCw, Search } from "lucide-react";
import { Card, PageHeader } from "@/shared/components/Card";
import { distanceMetersBetween } from "@/shared/lib/geo";
import { sanitizeText } from "@/shared/lib/sanitize";
import {
  StationList,
  type StationListItem,
} from "@/features/stations/components/StationList";
import { usePublicStations } from "@/features/stations/hooks/use-public-stations";
import type {
  StationKind,
  StationsOutletContext,
} from "@/features/stations/types";

type KindFilter = StationKind | "ALL";

const STATION_NEARBY_RADIUS_METERS = 30_000;

const FILTERS: readonly { value: KindFilter; label: string }[] = [
  { value: "ALL", label: "Todas as estruturas" },
  { value: "FIXED", label: "Postos fixos" },
  { value: "MOBILE", label: "Bases móveis" },
];

/**
 * Postos e bases visíveis no mapa agora.
 *
 * <p>Ordena do mais próximo para o mais distante quando a localização do
 * aparelho foi consentida. Clicar em qualquer posto centraliza o mapa e abre
 * a ficha com imagens e rota.
 */
export function LifeguardsPage() {
  const { userCoords, locationConsent, onRetryLocation, onSelectStation } =
    useOutletContext<StationsOutletContext>();
  const [query, setQuery] = useState("");
  const [kindFilter, setKindFilter] = useState<KindFilter>("ALL");
  const { stations, status, message, reload } = usePublicStations(userCoords);

  const filtered = useMemo<readonly StationListItem[]>(() => {
    const term = sanitizeText(query, 80).toLocaleLowerCase("pt-BR");
    const items: StationListItem[] = stations
      .filter((station) => {
        const matchesKind = kindFilter === "ALL" || station.kind === kindFilter;
        const matchesTerm =
          term.length === 0 ||
          `${station.name} ${station.beachName ?? ""}`
            .toLocaleLowerCase("pt-BR")
            .includes(term);
        return matchesKind && matchesTerm;
      })
      .map((station) => ({
        ...station,
        distanceMeters: userCoords
          ? distanceMetersBetween(userCoords, station)
          : undefined,
      }))
      .filter(
        (station) =>
          station.distanceMeters === undefined ||
          station.distanceMeters <= STATION_NEARBY_RADIUS_METERS,
      );

    if (userCoords) {
      items.sort(
        (a, b) =>
          (a.distanceMeters ?? Number.POSITIVE_INFINITY) -
          (b.distanceMeters ?? Number.POSITIVE_INFINITY),
      );
    }

    return items;
  }, [stations, query, kindFilter, userCoords]);

  return (
    <div className="grid gap-3">
      <PageHeader
        title="Postos de Guarda-Vidas"
        subtitle={
          userCoords
            ? "Estruturas num raio de até 30 km, da mais próxima para a mais distante."
            : "Postos fixos ativos e bases móveis com plantão em andamento."
        }
      />

      {!locationConsent ? (
        <Card className="border-ocean-200 bg-ocean-50/50">
          <p className="text-xs font-bold text-ocean-950">
            Quer ver os postos mais próximos primeiro?
          </p>
          <p className="mt-0.5 text-[11px] leading-snug text-ocean-700">
            Sua posição não é salva nem rastreada: serve só para ordenar os
            postos por distância.
          </p>
          <button
            type="button"
            onClick={onRetryLocation}
            className="mt-2 inline-flex min-h-8 items-center gap-1.5 rounded-xl bg-ocean-950 px-3 text-xs font-bold text-white transition hover:bg-ocean-900"
          >
            <Navigation aria-hidden="true" className="size-3.5" />
            Permitir localização
          </button>
        </Card>
      ) : null}

      {status === "error" ? (
        <Card className="border-dashed bg-ocean-50/40 text-center">
          <p className="text-sm font-bold text-ocean-950">
            Não foi possível carregar os postos
          </p>
          <p className="mt-1 text-xs text-ocean-700">
            {message ?? "Tente de novo em instantes."}
          </p>
          <button
            type="button"
            onClick={reload}
            className="mt-2 inline-flex min-h-9 items-center gap-1.5 rounded-xl border border-ocean-300 bg-white px-3 text-xs font-bold text-ocean-900 hover:bg-ocean-50"
          >
            <RefreshCw aria-hidden="true" className="size-3.5" />
            Tentar de novo
          </button>
        </Card>
      ) : status === "loading" ? (
        <output className="block py-6 text-center text-sm font-semibold text-ocean-600">
          Carregando postos e bases
        </output>
      ) : (
        <>
          <div className="grid gap-2">
            <label className="relative block">
              <span className="sr-only">Buscar posto ou praia</span>
              <Search
                aria-hidden="true"
                className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-ocean-500"
              />
              <input
                type="search"
                value={query}
                maxLength={80}
                onChange={(event) => setQuery(event.target.value)}
                placeholder="Filtrar posto ou praia..."
                className="min-h-10 w-full rounded-xl border border-ocean-200 bg-white pl-9 pr-3 text-sm text-ocean-950 placeholder:text-ocean-400"
              />
            </label>

            <div className="flex flex-wrap gap-1.5">
              {FILTERS.map((filter) => (
                <button
                  key={filter.value}
                  type="button"
                  onClick={() => setKindFilter(filter.value)}
                  aria-pressed={kindFilter === filter.value}
                  className={[
                    "min-h-8 rounded-full px-3 py-1 text-xs font-bold transition",
                    kindFilter === filter.value
                      ? "bg-ocean-950 text-white"
                      : "border border-ocean-200 bg-white text-ocean-800 hover:bg-ocean-50",
                  ].join(" ")}
                >
                  {filter.label}
                </button>
              ))}
            </div>
          </div>

          <StationList
            stations={filtered}
            onSelect={onSelectStation}
            emptyTitle={
              stations.length === 0
                ? "Nenhum posto ou base em operação agora"
                : userCoords
                  ? "Nenhum posto ou base encontrado num raio de 30 km"
                  : "Nenhuma estrutura com esse filtro"
            }
            emptyHint={
              stations.length === 0
                ? "A estrutura aparece aqui quando o órgão ativa o posto ou quando a base móvel abre plantão."
                : "Ajuste a busca ou troque o tipo de estrutura."
            }
          />
        </>
      )}
    </div>
  );
}
