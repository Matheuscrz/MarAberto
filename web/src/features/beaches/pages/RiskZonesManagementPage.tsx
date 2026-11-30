import { useCallback, useEffect, useMemo, useState } from "react";
import type { FormEvent } from "react";
import type { Polygon } from "geojson";
import {
  AlertTriangle,
  CheckCircle2,
  Edit3,
  Eye,
  EyeOff,
  Plus,
  Trash2,
  X,
} from "lucide-react";
import { RiskZonePolygonPicker } from "@/features/map";
import { fetchBeachMap } from "@/features/beaches/api/beaches";
import {
  confirmRiskZone,
  createRiskZone,
  deleteRiskZone,
  fetchManageRiskZones,
  fetchRiskZoneBeaches,
  riskZoneErrorMessage,
  setRiskZoneActive,
  updateRiskZone,
} from "@/features/beaches/api/risk-zones";
import {
  RISK_PERSISTENCE_LABEL,
  RISK_TYPE_COLOR,
  RISK_TYPE_LABEL,
  boundsTuple,
  type BeachMap,
  type RiskPersistence,
  type RiskType,
  type RiskZoneBeachOption,
  type RiskZoneView,
} from "@/features/beaches/types";
import { formatDateTime } from "@/shared/lib/format";
import { sanitizeText } from "@/shared/lib/sanitize";

type StatusFilter = "ALL" | "ACTIVE" | "INACTIVE";

const RISK_TYPES = Object.keys(RISK_TYPE_LABEL) as RiskType[];

function defaultValidUntilLocal(): string {
  const date = new Date(Date.now() + 7 * 24 * 60 * 60 * 1000);
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(
    date.getDate(),
  )}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

function toLocalDateTimeInput(iso: string | null): string {
  if (!iso) return defaultValidUntilLocal();
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return defaultValidUntilLocal();
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(
    date.getDate(),
  )}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

/**
 * Gestão operacional de zonas de risco (Coordenação e Guarda-Vidas).
 */
export function RiskZonesManagementPage() {
  const [zones, setZones] = useState<readonly RiskZoneView[]>([]);
  const [beaches, setBeaches] = useState<readonly RiskZoneBeachOption[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<string | null>(null);

  const [filterBeachId, setFilterBeachId] = useState("");
  const [filterStatus, setFilterStatus] = useState<StatusFilter>("ALL");

  const [formOpen, setFormOpen] = useState(false);
  const [editingId, setEditingId] = useState<string | null>(null);
  const [beachId, setBeachId] = useState("");
  const [name, setName] = useState("");
  const [riskType, setRiskType] = useState<RiskType>("RIP_CURRENT");
  const [persistence, setPersistence] = useState<RiskPersistence>("PERMANENT");
  const [validUntil, setValidUntil] = useState(defaultValidUntilLocal);
  const [description, setDescription] = useState("");
  const [geometry, setGeometry] = useState<Polygon | null>(null);
  const [beachMap, setBeachMap] = useState<BeachMap | null>(null);
  const [saving, setSaving] = useState(false);
  const [busyId, setBusyId] = useState<string | null>(null);

  const loadAll = useCallback(async () => {
    setError(null);
    try {
      const [zonesData, beachesData] = await Promise.all([
        fetchManageRiskZones(),
        fetchRiskZoneBeaches(),
      ]);
      setZones(zonesData);
      setBeaches(beachesData);
      setBeachId((current) => current || beachesData[0]?.id || "");
    } catch (err) {
      setError(riskZoneErrorMessage(err));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    let cancelled = false;
    void Promise.all([fetchManageRiskZones(), fetchRiskZoneBeaches()])
      .then(([zonesData, beachesData]) => {
        if (cancelled) return;
        setZones(zonesData);
        setBeaches(beachesData);
        setBeachId((current) => current || beachesData[0]?.id || "");
        setLoading(false);
      })
      .catch((err) => {
        if (cancelled) return;
        setError(riskZoneErrorMessage(err));
        setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    if (!formOpen || !beachId) return;
    let cancelled = false;
    void fetchBeachMap(beachId)
      .then((map) => {
        if (!cancelled) setBeachMap(map);
      })
      .catch(() => {
        if (!cancelled) setBeachMap(null);
      });
    return () => {
      cancelled = true;
    };
  }, [formOpen, beachId]);

  const activeBeachMap =
    formOpen && beachId && beachMap?.id === beachId ? beachMap : null;

  const filteredZones = useMemo(
    () =>
      zones.filter((zone) => {
        if (filterBeachId && zone.beachId !== filterBeachId) return false;
        if (filterStatus === "ACTIVE" && !zone.active) return false;
        if (filterStatus === "INACTIVE" && zone.active) return false;
        return true;
      }),
    [zones, filterBeachId, filterStatus],
  );

  const openNewForm = () => {
    setEditingId(null);
    setBeachId(beaches[0]?.id ?? "");
    setName("");
    setRiskType("RIP_CURRENT");
    setPersistence("PERMANENT");
    setValidUntil(defaultValidUntilLocal());
    setDescription("");
    setGeometry(null);
    setError(null);
    setFeedback(null);
    setFormOpen(true);
  };

  const openEditForm = (zone: RiskZoneView) => {
    setEditingId(zone.id);
    setBeachId(zone.beachId);
    setName(zone.name);
    setRiskType(zone.riskType);
    setPersistence(zone.persistence);
    setValidUntil(toLocalDateTimeInput(zone.validUntil));
    setDescription(zone.description ?? "");
    setGeometry(zone.geometry);
    setError(null);
    setFeedback(null);
    setFormOpen(true);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (!beachId) {
      setError("Selecione uma área de banho.");
      return;
    }
    if (!geometry) {
      setError("Marque pelo menos 3 pontos no mapa para delimitar a área.");
      return;
    }

    let validUntilIso: string | null = null;
    if (persistence === "SEMI_PERMANENT") {
      const parsed = new Date(validUntil);
      if (Number.isNaN(parsed.getTime())) {
        setError("Informe uma data de validade válida.");
        return;
      }
      validUntilIso = parsed.toISOString();
    }

    setSaving(true);
    setError(null);
    setFeedback(null);
    try {
      const payload = {
        beachId,
        name: name.trim(),
        riskType,
        description: description.trim() ? description.trim() : null,
        persistence,
        validUntil: validUntilIso,
        geometry,
      };
      if (editingId) {
        await updateRiskZone(editingId, payload);
        setFeedback("Zona de risco atualizada.");
      } else {
        await createRiskZone(payload);
        setFeedback("Zona de risco cadastrada e publicada no mapa.");
      }
      setFormOpen(false);
      await loadAll();
    } catch (err) {
      setError(riskZoneErrorMessage(err));
    } finally {
      setSaving(false);
    }
  };

  const handleToggleActive = async (zone: RiskZoneView) => {
    setBusyId(zone.id);
    setError(null);
    setFeedback(null);
    try {
      await setRiskZoneActive(zone.id, !zone.active);
      setFeedback(
        zone.active ? "Zona ocultada do mapa público." : "Zona reativada no mapa.",
      );
      await loadAll();
    } catch (err) {
      setError(riskZoneErrorMessage(err));
    } finally {
      setBusyId(null);
    }
  };

  const handleConfirm = async (zone: RiskZoneView) => {
    setBusyId(zone.id);
    setError(null);
    setFeedback(null);
    try {
      await confirmRiskZone(zone.id);
      setFeedback("Confirmação em campo registrada.");
      await loadAll();
    } catch (err) {
      setError(riskZoneErrorMessage(err));
    } finally {
      setBusyId(null);
    }
  };

  const handleDelete = async (zone: RiskZoneView) => {
    setBusyId(zone.id);
    setError(null);
    setFeedback(null);
    try {
      await deleteRiskZone(zone.id);
      setFeedback("Zona de risco removida.");
      await loadAll();
    } catch (err) {
      setError(riskZoneErrorMessage(err));
    } finally {
      setBusyId(null);
    }
  };

  return (
    <div className="grid gap-4">
      <header className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-ocean-900/10 bg-white p-4 shadow-sm">
        <div>
          <h2 className="text-lg font-black text-ocean-950">Zonas de risco</h2>
          <p className="text-xs text-ocean-700">
            Delimite correntes de retorno, pedras, valas e outros perigos no
            mapa para orientar banhistas e equipes.
          </p>
        </div>
        <button
          type="button"
          onClick={formOpen ? () => setFormOpen(false) : openNewForm}
          disabled={beaches.length === 0}
          className="inline-flex min-h-10 items-center gap-1.5 rounded-xl bg-ocean-950 px-3.5 text-xs font-bold text-white transition hover:bg-ocean-900 disabled:opacity-50"
        >
          {formOpen ? (
            <>
              <X aria-hidden="true" className="size-4" />
              Fechar formulário
            </>
          ) : (
            <>
              <Plus aria-hidden="true" className="size-4" />
              Nova zona de risco
            </>
          )}
        </button>
      </header>

      {error ? (
        <p
          role="alert"
          className="rounded-xl border border-coral-200 bg-coral-50 px-4 py-3 text-xs font-semibold text-coral-800"
        >
          {error}
        </p>
      ) : null}

      {feedback ? (
        <output className="block rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-xs font-semibold text-emerald-900">
          {feedback}
        </output>
      ) : null}

      {formOpen ? (
        <form
          onSubmit={handleSubmit}
          className="grid gap-4 rounded-2xl border border-ocean-900/10 bg-white p-4 shadow-sm"
        >
          <div className="flex items-center justify-between border-b border-ocean-100 pb-2">
            <h3 className="text-sm font-black text-ocean-950">
              {editingId ? "Editar zona de risco" : "Cadastrar zona de risco"}
            </h3>
            <span
              className="inline-flex items-center gap-1.5 rounded-md px-2 py-0.5 text-[10px] font-black uppercase text-white"
              style={{ backgroundColor: RISK_TYPE_COLOR[riskType] }}
            >
              <AlertTriangle aria-hidden="true" className="size-3" />
              {RISK_TYPE_LABEL[riskType]}
            </span>
          </div>

          <div className="grid gap-3 md:grid-cols-2">
            <label className="grid gap-1 text-xs font-bold text-ocean-900">
              Área de banho
              <select
                value={beachId}
                onChange={(e) => setBeachId(e.target.value)}
                required
                className="min-h-10 rounded-xl border border-ocean-200 bg-white px-3 text-sm font-medium text-ocean-950"
              >
                {beaches.map((beach) => (
                  <option key={beach.id} value={beach.id}>
                    {beach.name} ({beach.municipality})
                  </option>
                ))}
              </select>
            </label>

            <label className="grid gap-1 text-xs font-bold text-ocean-900">
              Nome da zona
              <input
                type="text"
                required
                maxLength={120}
                value={name}
                onChange={(e) => setName(e.target.value)}
                placeholder="Ex.: Corrente da Passarela"
                className="min-h-10 rounded-xl border border-ocean-200 px-3 text-sm font-medium text-ocean-950"
              />
            </label>

            <label className="grid gap-1 text-xs font-bold text-ocean-900">
              Tipo de risco
              <select
                value={riskType}
                onChange={(e) => setRiskType(e.target.value as RiskType)}
                className="min-h-10 rounded-xl border border-ocean-200 bg-white px-3 text-sm font-medium text-ocean-950"
              >
                {RISK_TYPES.map((type) => (
                  <option key={type} value={type}>
                    {RISK_TYPE_LABEL[type]}
                  </option>
                ))}
              </select>
            </label>

            <label className="grid gap-1 text-xs font-bold text-ocean-900">
              Persistência
              <select
                value={persistence}
                onChange={(e) =>
                  setPersistence(e.target.value as RiskPersistence)
                }
                className="min-h-10 rounded-xl border border-ocean-200 bg-white px-3 text-sm font-medium text-ocean-950"
              >
                <option value="PERMANENT">
                  {RISK_PERSISTENCE_LABEL.PERMANENT}
                </option>
                <option value="SEMI_PERMANENT">
                  {RISK_PERSISTENCE_LABEL.SEMI_PERMANENT}
                </option>
              </select>
            </label>

            {persistence === "SEMI_PERMANENT" ? (
              <label className="grid gap-1 text-xs font-bold text-ocean-900">
                Válida até
                <input
                  type="datetime-local"
                  required
                  value={validUntil}
                  onChange={(e) => setValidUntil(e.target.value)}
                  className="min-h-10 rounded-xl border border-ocean-200 px-3 text-sm font-medium text-ocean-950"
                />
              </label>
            ) : null}

            <label className="grid gap-1 text-xs font-bold text-ocean-900 md:col-span-2">
              Orientação de segurança (opcional)
              <textarea
                rows={2}
                maxLength={2000}
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                placeholder="Ex.: Vala profunda após a arrebentação; mantenha água abaixo da cintura."
                className="rounded-xl border border-ocean-200 p-2.5 text-sm font-medium text-ocean-950"
              />
            </label>
          </div>

          <RiskZonePolygonPicker
            key={editingId ?? "new"}
            value={geometry}
            color={RISK_TYPE_COLOR[riskType]}
            beachBoundary={activeBeachMap?.geometry ?? null}
            focusBbox={activeBeachMap ? boundsTuple(activeBeachMap.bbox) : null}
            onChange={setGeometry}
          />

          <div className="flex flex-wrap justify-end gap-2">
            <button
              type="button"
              onClick={() => setFormOpen(false)}
              className="min-h-10 rounded-xl border border-ocean-200 px-4 text-xs font-bold text-ocean-800 hover:bg-ocean-50"
            >
              Cancelar
            </button>
            <button
              type="submit"
              disabled={saving}
              className="min-h-10 rounded-xl bg-ocean-950 px-4 text-xs font-bold text-white transition hover:bg-ocean-900 disabled:opacity-60"
            >
              {saving
                ? "Salvando..."
                : editingId
                  ? "Salvar alterações"
                  : "Publicar zona de risco"}
            </button>
          </div>
        </form>
      ) : null}

      <section className="grid gap-3 rounded-2xl border border-ocean-900/10 bg-white p-4 shadow-sm">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-1.5">
            {(["ALL", "ACTIVE", "INACTIVE"] as const).map((status) => (
              <button
                key={status}
                type="button"
                onClick={() => setFilterStatus(status)}
                className={[
                  "min-h-8 rounded-full px-3 text-xs font-bold transition",
                  filterStatus === status
                    ? "bg-ocean-950 text-white"
                    : "bg-ocean-50 text-ocean-700 hover:bg-ocean-100",
                ].join(" ")}
              >
                {status === "ALL"
                  ? "Todas"
                  : status === "ACTIVE"
                    ? "Ativas"
                    : "Inativas"}
              </button>
            ))}
          </div>

          <select
            aria-label="Filtrar por praia"
            value={filterBeachId}
            onChange={(e) => setFilterBeachId(e.target.value)}
            className="min-h-9 rounded-xl border border-ocean-200 bg-white px-3 text-xs font-semibold text-ocean-900"
          >
            <option value="">Todas as áreas de banho</option>
            {beaches.map((beach) => (
              <option key={beach.id} value={beach.id}>
                {beach.name}
              </option>
            ))}
          </select>
        </div>

        {loading ? (
          <p className="py-6 text-center text-xs text-ocean-600">
            Carregando zonas de risco...
          </p>
        ) : filteredZones.length === 0 ? (
          <p className="py-6 text-center text-xs text-ocean-600">
            Nenhuma zona de risco cadastrada para este filtro.
          </p>
        ) : (
          <ul className="grid gap-2.5">
            {filteredZones.map((zone) => {
              const isBusy = busyId === zone.id;
              return (
                <li
                  key={zone.id}
                  className="flex flex-wrap items-start justify-between gap-3 rounded-xl border border-ocean-100 bg-ocean-50/40 p-3"
                >
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center gap-1.5">
                      <span
                        className="inline-flex items-center gap-1 rounded-md px-2 py-0.5 text-[10px] font-black uppercase text-white"
                        style={{ backgroundColor: zone.color }}
                      >
                        {RISK_TYPE_LABEL[zone.riskType]}
                      </span>
                      <span
                        className={[
                          "rounded-md px-2 py-0.5 text-[10px] font-bold uppercase",
                          zone.active
                            ? "bg-emerald-100 text-emerald-900"
                            : "bg-slate-200 text-slate-700",
                        ].join(" ")}
                      >
                        {zone.active ? "Ativa" : "Inativa"}
                      </span>
                      <span className="text-[11px] font-semibold text-ocean-600">
                        {RISK_PERSISTENCE_LABEL[zone.persistence]}
                      </span>
                    </div>

                    <h3 className="mt-1 text-sm font-black text-ocean-950">
                      {sanitizeText(zone.name, 120)}
                    </h3>
                    <p className="text-xs font-semibold text-ocean-700">
                      {sanitizeText(zone.beachName, 120)}
                    </p>
                    {zone.description ? (
                      <p className="mt-1 text-xs text-ocean-700">
                        {sanitizeText(zone.description, 300)}
                      </p>
                    ) : null}
                    <p className="mt-1 text-[11px] text-ocean-500">
                      {zone.validUntil
                        ? `Válida até ${formatDateTime(zone.validUntil)} · `
                        : ""}
                      {zone.lastConfirmedAt
                        ? `Confirmada em ${formatDateTime(zone.lastConfirmedAt)}`
                        : "Sem confirmação recente"}
                    </p>
                  </div>

                  <div className="flex flex-wrap items-center gap-1.5">
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={() => openEditForm(zone)}
                      className="inline-flex min-h-8 items-center gap-1 rounded-lg border border-ocean-200 bg-white px-2.5 text-xs font-bold text-ocean-900 hover:bg-ocean-50 disabled:opacity-50"
                    >
                      <Edit3 aria-hidden="true" className="size-3.5" />
                      Editar
                    </button>
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={() => void handleConfirm(zone)}
                      className="inline-flex min-h-8 items-center gap-1 rounded-lg border border-ocean-200 bg-white px-2.5 text-xs font-bold text-ocean-900 hover:bg-ocean-50 disabled:opacity-50"
                    >
                      <CheckCircle2 aria-hidden="true" className="size-3.5" />
                      Confirmar
                    </button>
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={() => void handleToggleActive(zone)}
                      className="inline-flex min-h-8 items-center gap-1 rounded-lg border border-ocean-200 bg-white px-2.5 text-xs font-bold text-ocean-900 hover:bg-ocean-50 disabled:opacity-50"
                    >
                      {zone.active ? (
                        <>
                          <EyeOff aria-hidden="true" className="size-3.5" />
                          Ocultar
                        </>
                      ) : (
                        <>
                          <Eye aria-hidden="true" className="size-3.5" />
                          Ativar
                        </>
                      )}
                    </button>
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={() => void handleDelete(zone)}
                      className="inline-flex min-h-8 items-center gap-1 rounded-lg border border-coral-200 bg-white px-2.5 text-xs font-bold text-coral-700 hover:bg-coral-50 disabled:opacity-50"
                    >
                      <Trash2 aria-hidden="true" className="size-3.5" />
                      Excluir
                    </button>
                  </div>
                </li>
              );
            })}
          </ul>
        )}
      </section>
    </div>
  );
}
