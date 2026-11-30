import { MapPin, MapPinned, Radio, Shield } from "lucide-react";
import { Card } from "@/shared/components/Card";
import { PhotoGallery } from "@/shared/components/PhotoGallery";
import { formatDateTime, formatDistance } from "@/shared/lib/format";
import { sanitizeText } from "@/shared/lib/sanitize";
import { STATION_KIND_LABEL, type PublicStation } from "@/features/stations/types";

export interface StationListItem extends PublicStation {
  readonly distanceMeters?: number;
}

interface StationListProps {
  readonly stations: readonly StationListItem[];
  /** Texto do estado vazio; a tela escolhe o motivo. */
  readonly emptyTitle: string;
  readonly emptyHint?: string;
  readonly onSelect?: (station: PublicStation) => void;
}

/**
 * Lista somente leitura de postos fixos e bases móveis.
 *
 * <p>Quando `onSelect` é informado (aba pública de Guarda-Vidas), clicar na
 * estrutura centraliza o mapa nela e abre a ficha com fotos e rotas.
 */
export function StationList({
  stations,
  emptyTitle,
  emptyHint,
  onSelect,
}: StationListProps) {
  if (stations.length === 0) {
    return (
      <Card className="border-dashed bg-ocean-50/40 text-center">
        <p className="text-sm font-bold text-ocean-950">{emptyTitle}</p>
        {emptyHint ? (
          <p className="mt-1 text-xs text-ocean-700">{emptyHint}</p>
        ) : null}
      </Card>
    );
  }

  return (
    <ul className="grid gap-3">
      {stations.map((station) => (
        <li key={`${station.kind}:${station.id}`}>
          <Card className="flex flex-col gap-2.5">
            {onSelect ? (
              <button
                type="button"
                onClick={() => onSelect(station)}
                className="group -m-1 flex w-full flex-col gap-1.5 rounded-xl p-1 text-left transition hover:bg-ocean-50/70"
              >
                <div className="flex w-full flex-wrap items-start justify-between gap-2">
                  <div>
                    <span
                      className={`inline-flex items-center gap-1 rounded-md border px-2 py-0.5 text-[10px] font-black uppercase tracking-wider ${
                        station.kind === "MOBILE"
                          ? "border-amber-200 bg-amber-100 text-amber-900"
                          : "border-ocean-200 bg-ocean-100 text-ocean-900"
                      }`}
                    >
                      {station.kind === "MOBILE" ? (
                        <Radio aria-hidden="true" className="size-3" />
                      ) : (
                        <Shield aria-hidden="true" className="size-3" />
                      )}
                      {STATION_KIND_LABEL[station.kind]}
                    </span>
                    <h2 className="mt-1 text-sm font-black text-ocean-950 group-hover:text-ocean-700">
                      {sanitizeText(station.name, 120)}
                    </h2>
                    {station.beachName ? (
                      <p className="flex items-center gap-1 text-[11px] text-ocean-600">
                        <MapPin aria-hidden="true" className="size-3 shrink-0" />
                        {sanitizeText(station.beachName, 120)}
                      </p>
                    ) : null}
                  </div>
                  <div className="flex flex-col items-end gap-1">
                    {station.distanceMeters !== undefined ? (
                      <span className="rounded-full bg-ocean-950 px-2 py-0.5 text-[10px] font-bold text-white">
                        {formatDistance(station.distanceMeters)}
                      </span>
                    ) : null}
                    {station.positionUpdatedAt ? (
                      <span className="text-right text-[10px] text-ocean-500">
                        Posição de
                        <br />
                        {formatDateTime(station.positionUpdatedAt)}
                      </span>
                    ) : null}
                  </div>
                </div>
                <span className="inline-flex items-center gap-1 text-[11px] font-bold text-ocean-700 group-hover:text-ocean-950">
                  <MapPinned aria-hidden="true" className="size-3.5" />
                  Ver no mapa e abrir ficha
                </span>
              </button>
            ) : (
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div>
                  <span
                    className={`inline-flex items-center gap-1 rounded-md border px-2 py-0.5 text-[10px] font-black uppercase tracking-wider ${
                      station.kind === "MOBILE"
                        ? "border-amber-200 bg-amber-100 text-amber-900"
                        : "border-ocean-200 bg-ocean-100 text-ocean-900"
                    }`}
                  >
                    {station.kind === "MOBILE" ? (
                      <Radio aria-hidden="true" className="size-3" />
                    ) : (
                      <Shield aria-hidden="true" className="size-3" />
                    )}
                    {STATION_KIND_LABEL[station.kind]}
                  </span>
                  <h2 className="mt-1 text-sm font-black text-ocean-950">
                    {sanitizeText(station.name, 120)}
                  </h2>
                  {station.beachName ? (
                    <p className="text-[11px] text-ocean-600">
                      {sanitizeText(station.beachName, 120)}
                    </p>
                  ) : null}
                </div>
                {station.positionUpdatedAt ? (
                  <span className="text-right text-[10px] text-ocean-500">
                    Posição de
                    <br />
                    {formatDateTime(station.positionUpdatedAt)}
                  </span>
                ) : null}
              </div>
            )}

            <PhotoGallery
              urls={station.photoUrls}
              label={sanitizeText(station.name, 120)}
              compact
              openLabel="Ampliar foto do posto"
            />
          </Card>
        </li>
      ))}
    </ul>
  );
}
