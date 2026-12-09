import { useMemo } from "react";
import { useOutletContext } from "react-router-dom";
import { MapPin, Navigation, RefreshCw } from "lucide-react";
import { BEACH_KIND_LABEL } from "@/features/beaches";
import { formatDistance, normalizeSearchText } from "@/shared/lib/format";
import { sanitizeText } from "@/shared/lib/sanitize";
import type { HomeOutletContext } from "@/app/layout/RootLayout";

/**
 * Conteúdo do painel quando o usuário está na home: praias importadas do
 * mapeamento num raio de até 30 km, filtráveis pelo campo de busca.
 */
export function HomePage() {
  const {
    query,
    searchResults,
    searchLoading,
    searchFailed,
    beaches,
    status,
    message,
    onRetryLocation,
    onSelectBeach,
    onSelectSearchHit,
  } = useOutletContext<HomeOutletContext>();

  const hasQuery = sanitizeText(query, 80).length > 0;

  const filteredBeaches = useMemo(() => {
    const term = normalizeSearchText(sanitizeText(query, 80));
    if (!term) return beaches;
    return beaches.filter((beach) =>
      normalizeSearchText(
        `${beach.name} ${beach.municipality} ${beach.state}`,
      ).includes(term),
    );
  }, [query, beaches]);

  if (hasQuery && !searchFailed) {
    return (
      <SearchResultsPanel
        searchLoading={searchLoading}
        searchResults={searchResults}
        onSelectSearchHit={onSelectSearchHit}
      />
    );
  }

  if (status === "idle") {
    return (
      <div className="mt-2 rounded-xl border border-ocean-200 bg-ocean-50/60 p-4">
        <p className="text-xs font-bold text-ocean-950">
          Ative a localização para ver praias próximas
        </p>
        <p className="mt-1 text-[11px] leading-snug text-ocean-700">
          Sua posição não é salva nem rastreada: ela serve só para listar
          praias num raio de 30 km e gerar uma previsão aproximada de ocupação
          por setor (não é um valor real).
        </p>
        <button
          type="button"
          onClick={onRetryLocation}
          className="mt-2.5 inline-flex min-h-8 items-center gap-1.5 rounded-lg bg-ocean-950 px-3 text-[11px] font-bold text-white transition hover:bg-ocean-900"
        >
          <Navigation aria-hidden="true" className="size-3.5" />
          Permitir localização
        </button>
      </div>
    );
  }

  if (status === "locating") {
    return (
      <div className="mt-2 flex items-center gap-2 rounded-xl border border-ocean-100 bg-ocean-50/60 p-4">
        <Navigation aria-hidden="true" className="size-4 text-ocean-500" />
        <output className="text-xs font-semibold text-ocean-800">
          Obtendo sua localização para listar as praias num raio de 30 km...
        </output>
      </div>
    );
  }

  if (status === "error" || status === "empty") {
    return (
      <div className="mt-2 rounded-xl border border-dashed border-ocean-200 bg-ocean-50/40 p-4 text-center">
        <p className="text-xs font-bold text-ocean-900">
          {status === "empty"
            ? "Nenhuma praia por perto"
            : "Não foi possível localizar você"}
        </p>
        <p className="mt-0.5 text-[11px] text-ocean-600">{message}</p>
        <button
          type="button"
          onClick={onRetryLocation}
          className="mt-2 inline-flex min-h-8 items-center gap-1.5 rounded-lg border border-ocean-300 bg-white px-3 text-[11px] font-bold text-ocean-900 hover:bg-ocean-50"
        >
          <RefreshCw aria-hidden="true" className="size-3.5" />
          Tentar de novo
        </button>
      </div>
    );
  }

  return (
    <div>
      <h2 className="flex items-center justify-between text-xs font-bold uppercase tracking-wider text-ocean-500">
        <span>Praias num raio de 30 km</span>
        <span>{filteredBeaches.length}</span>
      </h2>

      {filteredBeaches.length === 0 ? (
        <div className="mt-2 rounded-xl border border-dashed border-ocean-200 bg-ocean-50/40 p-4 text-center">
          <p className="text-xs font-bold text-ocean-900">
            Nenhuma praia encontrada
          </p>
          <p className="mt-0.5 text-[11px] text-ocean-600">
            Ajuste a busca ou amplie a área de cobertura.
          </p>
        </div>
      ) : (
        <ul className="mt-2 grid gap-2">
          {filteredBeaches.map((beach) => (
            <li key={beach.id}>
              <button
                type="button"
                onClick={() => onSelectBeach(beach)}
                className="w-full rounded-xl border border-ocean-100 bg-white p-3 text-left transition hover:border-ocean-300 hover:bg-ocean-50/40"
              >
                <div className="flex items-start justify-between gap-2">
                  <div>
                    <p className="font-bold text-ocean-950">{beach.name}</p>
                    <p className="text-xs text-ocean-600">
                      {[
                        BEACH_KIND_LABEL[beach.kind],
                        beach.municipality,
                        beach.state,
                      ]
                        .filter(Boolean)
                        .join(" · ")}
                    </p>
                  </div>
                  <span className="shrink-0 rounded-full bg-ocean-50 px-2 py-0.5 text-[11px] font-bold text-ocean-700">
                    {formatDistance(beach.distanceMeters)}
                  </span>
                </div>
                <p className="mt-2 flex items-center gap-1 text-[11px] text-ocean-600">
                  <MapPin aria-hidden="true" className="size-3" />
                  {beach.sectorCount === 1
                    ? "1 setor mapeado"
                    : `${beach.sectorCount} setores mapeados`}
                </p>
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

function SearchResultsPanel({
  searchLoading,
  searchResults,
  onSelectSearchHit,
}: {
  readonly searchLoading: boolean;
  readonly searchResults: HomeOutletContext["searchResults"];
  readonly onSelectSearchHit: HomeOutletContext["onSelectSearchHit"];
}) {
  return (
    <div>
      <h2 className="flex items-center justify-between text-xs font-bold uppercase tracking-wider text-ocean-500">
        <span>Resultados da busca</span>
        <span>{searchLoading ? "..." : searchResults.length}</span>
      </h2>

      {searchLoading && searchResults.length === 0 ? (
        <output className="mt-2 block rounded-xl border border-ocean-100 bg-ocean-50/60 p-4 text-center text-xs font-semibold text-ocean-700">
          Buscando praias e setores...
        </output>
      ) : (
        <SearchResultsList
          searchResults={searchResults}
          onSelectSearchHit={onSelectSearchHit}
        />
      )}
    </div>
  );
}

function SearchResultsList({
  searchResults,
  onSelectSearchHit,
}: {
  readonly searchResults: HomeOutletContext["searchResults"];
  readonly onSelectSearchHit: HomeOutletContext["onSelectSearchHit"];
}) {
  if (searchResults.length === 0) {
    return (
      <div className="mt-2 rounded-xl border border-dashed border-ocean-200 bg-ocean-50/40 p-4 text-center">
        <p className="text-xs font-bold text-ocean-900">
          Nenhuma praia ou setor encontrado
        </p>
        <p className="mt-0.5 text-[11px] text-ocean-600">
          Tente outro nome de praia, setor ou município.
        </p>
      </div>
    );
  }

  return (
    <ul className="mt-2 grid gap-2">
      {searchResults.map((hit) => (
        <li key={`${hit.kind}-${hit.beachId}-${hit.sectorId ?? "area"}`}>
          <button
            type="button"
            onClick={() => onSelectSearchHit(hit)}
            className="w-full rounded-xl border border-ocean-100 bg-white p-3 text-left transition hover:border-ocean-300 hover:bg-ocean-50/40"
          >
            <div className="flex items-start justify-between gap-2">
              <div>
                <div className="flex items-center gap-1.5">
                  <p className="font-bold text-ocean-950">{hit.title}</p>
                  <span className="rounded-full bg-ocean-50 px-2 py-0.5 text-[10px] font-bold text-ocean-700">
                    {hit.kind === "SECTOR"
                      ? "Setor"
                      : BEACH_KIND_LABEL[hit.beachKind]}
                  </span>
                </div>
                {hit.subtitle ? (
                  <p className="text-xs text-ocean-600">{hit.subtitle}</p>
                ) : null}
              </div>
              {hit.distanceMeters !== null ? (
                <span className="shrink-0 rounded-full bg-ocean-50 px-2 py-0.5 text-[11px] font-bold text-ocean-700">
                  {formatDistance(hit.distanceMeters)}
                </span>
              ) : null}
            </div>
          </button>
        </li>
      ))}
    </ul>
  );
}
