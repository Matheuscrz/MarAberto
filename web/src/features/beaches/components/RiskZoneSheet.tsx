import { useRef } from "react";
import { AlertTriangle, Calendar, CheckCircle2, MapPin, X } from "lucide-react";
import { formatDateTime } from "@/shared/lib/format";
import { sanitizeText } from "@/shared/lib/sanitize";
import { useOverlay } from "@/shared/lib/overlay";
import {
  RISK_PERSISTENCE_LABEL,
  RISK_TYPE_LABEL,
  type RiskZoneProperties,
} from "@/features/beaches/types";

interface RiskZoneSheetProps {
  readonly zone: RiskZoneProperties;
  readonly onClose: () => void;
}

/**
 * Ficha da zona de risco aberta ao clicar em um polígono do mapa.
 */
export function RiskZoneSheet({ zone, onClose }: RiskZoneSheetProps) {
  const panelRef = useRef<HTMLDialogElement | null>(null);
  useOverlay(true, panelRef, onClose);

  return (
    <div className="pointer-events-auto absolute inset-x-2 bottom-2 z-40 md:inset-x-auto md:bottom-4 md:right-4 md:w-96">
      <dialog
        ref={panelRef}
        open
        aria-modal="false"
        aria-label={`Zona de risco ${sanitizeText(zone.name)}`}
        className="relative m-0 block max-h-[70dvh] w-full overflow-y-auto rounded-2xl border border-ocean-900/10 bg-white/95 p-4 shadow-2xl backdrop-blur"
      >
        <div className="flex items-start justify-between gap-2 border-b border-ocean-100 pb-3">
          <div>
            <span
              className="inline-flex items-center gap-1.5 rounded-md border px-2 py-0.5 text-[10px] font-black uppercase tracking-wider text-white shadow-sm"
              style={{
                backgroundColor: zone.color,
                borderColor: zone.color,
              }}
            >
              <AlertTriangle aria-hidden="true" className="size-3" />
              {RISK_TYPE_LABEL[zone.riskType]}
            </span>
            <h2 className="mt-1.5 text-base font-black text-ocean-950">
              {sanitizeText(zone.name, 120)}
            </h2>
            <p className="flex items-center gap-1 text-xs text-ocean-600">
              <MapPin aria-hidden="true" className="size-3" />
              {sanitizeText(zone.beachName, 120)}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Fechar zona de risco"
            className="grid size-9 shrink-0 place-items-center rounded-lg text-ocean-600 hover:bg-ocean-50"
          >
            <X aria-hidden="true" className="size-5" />
          </button>
        </div>

        <div className="mt-3 grid gap-2 text-xs text-ocean-800">
          <div className="rounded-xl border border-ocean-100 bg-ocean-50/70 p-2.5">
            <p className="font-bold text-ocean-950">
              {RISK_PERSISTENCE_LABEL[zone.persistence]}
            </p>
            {zone.validUntil ? (
              <p className="mt-0.5 flex items-center gap-1 text-[11px] text-ocean-700">
                <Calendar aria-hidden="true" className="size-3" />
                Válida até {formatDateTime(zone.validUntil)}
              </p>
            ) : null}
            {zone.lastConfirmedAt ? (
              <p className="mt-0.5 flex items-center gap-1 text-[11px] text-ocean-700">
                <CheckCircle2 aria-hidden="true" className="size-3" />
                Confirmada em {formatDateTime(zone.lastConfirmedAt)}
              </p>
            ) : null}
          </div>

          {zone.description ? (
            <p className="whitespace-pre-line rounded-xl border border-ocean-100 bg-white p-2.5 text-xs leading-relaxed text-ocean-800">
              {sanitizeText(zone.description, 2000)}
            </p>
          ) : null}
        </div>
      </dialog>
    </div>
  );
}
