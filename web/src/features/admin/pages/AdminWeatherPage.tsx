import { useEffect, useState, type FormEvent } from "react";
import { CloudSun, KeyRound, Save } from "lucide-react";
import { PageHeader } from "@/shared/components/Card";
import { ApiError } from "@/shared/lib/api-client";
import {
  fetchAdminWeatherConfig,
  updateAdminWeatherConfig,
  type AdminWeatherConfig,
  type WeatherProviderType,
} from "@/features/admin/api/weather";

export function AdminWeatherPage() {
  const [config, setConfig] = useState<AdminWeatherConfig | null>(null);
  const [enabled, setEnabled] = useState(false);
  const [provider, setProvider] = useState<WeatherProviderType>("OPENWEATHER");
  const [apiKey, setApiKey] = useState("");
  const [cacheTtlMinutes, setCacheTtlMinutes] = useState(60);
  const [dailyLimit, setDailyLimit] = useState(900);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [savedNotice, setSavedNotice] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    void (async () => {
      try {
        const data = await fetchAdminWeatherConfig();
        if (cancelled) return;
        setConfig(data);
        setEnabled(data.enabled);
        setProvider(data.provider);
        setCacheTtlMinutes(data.cacheTtlMinutes);
        setDailyLimit(data.dailyLimit);
      } catch (err) {
        if (!cancelled) {
          setError(
            err instanceof ApiError
              ? err.message
              : "Não foi possível carregar a configuração de clima.",
          );
        }
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, []);

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    setError(null);
    setSavedNotice(null);

    if (enabled && !config?.hasApiKey && apiKey.trim().length === 0) {
      setError("Informe o token da API meteorológica para habilitar o recurso.");
      return;
    }

    setSaving(true);
    try {
      const updated = await updateAdminWeatherConfig({
        enabled,
        provider,
        apiKey: apiKey.trim() || undefined,
        cacheTtlMinutes,
        dailyLimit,
      });
      setConfig(updated);
      setApiKey("");
      setSavedNotice("Configuração de clima salva com sucesso.");
    } catch (err) {
      setError(
        err instanceof ApiError
          ? err.message
          : "Não foi possível salvar a configuração.",
      );
    } finally {
      setSaving(false);
    }
  }

  const quotaPct =
    config && config.dailyLimit > 0
      ? Math.min(100, Math.round((config.dailyCallsCount / config.dailyLimit) * 100))
      : 0;

  return (
    <div>
      <PageHeader
        title="Integração climática"
        subtitle="Recurso opcional: habilite condições do tempo e recomendações por praia com cache e teto diário."
      />

      {loading ? (
        <div className="rounded-2xl border border-ocean-900/10 bg-white p-6 text-sm text-ocean-700">
          Carregando configuração...
        </div>
      ) : (
        <div className="grid gap-4 lg:grid-cols-3">
          <form
            onSubmit={(e) => void handleSubmit(e)}
            className="rounded-2xl border border-ocean-900/10 bg-white p-5 shadow-sm lg:col-span-2"
          >
            <div className="flex items-start justify-between gap-4 border-b border-ocean-900/10 pb-4">
              <div>
                <h2 className="flex items-center gap-2 text-sm font-semibold text-ocean-950">
                  <CloudSun aria-hidden="true" className="size-4 text-ocean-600" />
                  Exibição de clima para público e guarda-vidas
                </h2>
                <p className="mt-1 text-xs text-ocean-700">
                  Quando desabilitado, nenhuma consulta externa é realizada e o bloco climático fica oculto.
                </p>
              </div>
              <label className="inline-flex cursor-pointer items-center gap-2 text-xs font-semibold text-ocean-950">
                <input
                  type="checkbox"
                  checked={enabled}
                  onChange={(e) => setEnabled(e.target.checked)}
                  className="size-4 rounded border-ocean-300 text-ocean-950 focus:ring-ocean-600"
                />
                {enabled ? "Habilitado" : "Desabilitado"}
              </label>
            </div>

            <div className="mt-4 grid gap-4 sm:grid-cols-2">
              <div>
                <label
                  htmlFor="weather-provider"
                  className="block text-xs font-medium text-ocean-800"
                >
                  Provedor meteorológico
                </label>
                <select
                  id="weather-provider"
                  value={provider}
                  onChange={(e) => setProvider(e.target.value as WeatherProviderType)}
                  className="mt-1 w-full rounded-xl border border-ocean-900/15 bg-white px-3 py-2 text-sm text-ocean-950 focus:border-ocean-600 focus:outline-none"
                >
                  <option value="OPENWEATHER">OpenWeather (Forecast 5 slots)</option>
                  <option value="GOOGLE_WEATHER">Google Weather API</option>
                </select>
              </div>

              <div>
                <label
                  htmlFor="weather-token"
                  className="block text-xs font-medium text-ocean-800"
                >
                  Token da API {enabled && !config?.hasApiKey ? "(obrigatório)" : "(opcional para manter atual)"}
                </label>
                <div className="relative mt-1">
                  <KeyRound
                    aria-hidden="true"
                    className="pointer-events-none absolute left-3 top-2.5 size-4 text-ocean-500"
                  />
                  <input
                    id="weather-token"
                    type="password"
                    autoComplete="new-password"
                    value={apiKey}
                    onChange={(e) => setApiKey(e.target.value)}
                    placeholder={
                      config?.hasApiKey
                        ? `Salvo (${config.maskedApiKey ?? "cifrado"})`
                        : "Cole o token da API"
                    }
                    className="w-full rounded-xl border border-ocean-900/15 bg-white py-2 pl-9 pr-3 text-sm text-ocean-950 placeholder:text-ocean-400 focus:border-ocean-600 focus:outline-none"
                  />
                </div>
              </div>

              <div>
                <label
                  htmlFor="weather-ttl"
                  className="block text-xs font-medium text-ocean-800"
                >
                  Cache por praia (minutos)
                </label>
                <input
                  id="weather-ttl"
                  type="number"
                  min={15}
                  max={720}
                  value={cacheTtlMinutes}
                  onChange={(e) => setCacheTtlMinutes(Number(e.target.value))}
                  className="mt-1 w-full rounded-xl border border-ocean-900/15 bg-white px-3 py-2 font-mono text-sm tabular-nums text-ocean-950 focus:border-ocean-600 focus:outline-none"
                />
                <p className="mt-1 text-[11px] text-ocean-600">
                  Mínimo 15 min. Padrão 60 min reduz em ~95% as chamadas ao provedor.
                </p>
              </div>

              <div>
                <label
                  htmlFor="weather-limit"
                  className="block text-xs font-medium text-ocean-800"
                >
                  Teto diário de chamadas
                </label>
                <input
                  id="weather-limit"
                  type="number"
                  min={10}
                  max={10000}
                  value={dailyLimit}
                  onChange={(e) => setDailyLimit(Number(e.target.value))}
                  className="mt-1 w-full rounded-xl border border-ocean-900/15 bg-white px-3 py-2 font-mono text-sm tabular-nums text-ocean-950 focus:border-ocean-600 focus:outline-none"
                />
                <p className="mt-1 text-[11px] text-ocean-600">
                  Recomendado 900 para manter margem no limite gratuito de 1.000/dia.
                </p>
              </div>
            </div>

            {error ? (
              <p className="mt-4 rounded-xl border border-coral-200 bg-coral-50 px-3 py-2 text-xs font-medium text-coral-800">
                {error}
              </p>
            ) : null}

            {savedNotice ? (
              <p className="mt-4 rounded-xl border border-emerald-200 bg-emerald-50 px-3 py-2 text-xs font-medium text-emerald-800">
                {savedNotice}
              </p>
            ) : null}

            <div className="mt-5 flex justify-end">
              <button
                type="submit"
                disabled={saving}
                className="inline-flex min-h-10 items-center gap-2 rounded-xl bg-ocean-950 px-4 py-2 text-xs font-semibold text-white transition hover:bg-ocean-900 disabled:opacity-60"
              >
                <Save aria-hidden="true" className="size-3.5" />
                {saving ? "Salvando..." : "Salvar configuração"}
              </button>
            </div>
          </form>

          <aside className="rounded-2xl border border-ocean-900/10 bg-white p-5 shadow-sm">
            <h2 className="text-sm font-semibold text-ocean-950">
              Consumo de hoje
            </h2>
            <p className="mt-1 font-mono text-2xl font-semibold tabular-nums text-ocean-950">
              {config?.dailyCallsCount ?? 0}
              <span className="text-sm font-normal text-ocean-600">
                {" "}
                / {config?.dailyLimit ?? dailyLimit}
              </span>
            </p>
            <div className="mt-2 h-2 w-full overflow-hidden rounded-full bg-ocean-100">
              <div
                className="h-full rounded-full bg-ocean-700 transition-all"
                style={{ width: `${quotaPct}%` }}
              />
            </div>
            <p className="mt-3 text-xs leading-relaxed text-ocean-700">
              O backend compartilha o cache entre todos os banhistas e guarda-vidas,
              agrupa requisições simultâneas e serve a última leitura marcada como
              desatualizada se o teto diário for atingido.
            </p>
          </aside>
        </div>
      )}
    </div>
  );
}
