import { useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { ArrowLeft, Eye, EyeOff, Loader2, ShieldOff } from "lucide-react";
import { confirmMfaRecoveryRequest } from "@/features/auth/api";
import { ApiError } from "@/shared/lib/api-client";

/**
 * Confirmação de recuperação de MFA por e-mail (`/recuperar-mfa?token=...`).
 *
 * <p>Exige a senha atual além do link enviado ao e-mail (dupla confirmação)
 * para desativar o TOTP quando o usuário perde o aparelho e os códigos.
 */
export function MfaRecoveryPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const token = (searchParams.get("token") ?? "").trim();

  const [currentPassword, setCurrentPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (submitting || !token) return;

    setError(null);
    setSubmitting(true);
    try {
      await confirmMfaRecoveryRequest({ token, currentPassword });
      navigate("/login?mfa=recuperado", { replace: true });
    } catch (cause) {
      setError(recoveryErrorMessage(cause));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="flex min-h-dvh flex-col bg-ocean-950 text-white">
      <header className="flex items-center justify-between px-4 py-4 sm:px-8">
        <Link to="/" className="flex items-center gap-2">
          <img
            src="/brand/mark-96.png"
            alt=""
            aria-hidden="true"
            className="size-9 rounded-xl"
          />
          <div>
            <span className="block text-sm font-black tracking-tight">
              MarAberto
            </span>
            <span className="block text-[10px] font-medium text-white/65">
              Segurança balnear
            </span>
          </div>
        </Link>

        <Link
          to="/login"
          className="inline-flex items-center gap-1.5 rounded-full border border-white/15 px-3 py-1.5 text-xs font-semibold text-white/90 hover:bg-white/10"
        >
          <ArrowLeft aria-hidden="true" className="size-3.5" />
          Voltar ao login
        </Link>
      </header>

      <main className="flex flex-1 items-center justify-center px-4 pb-10">
        <section className="w-full max-w-md rounded-2xl border border-ocean-900/10 bg-white p-5 text-ocean-950 shadow-2xl sm:p-6">
          <div className="flex items-center gap-2.5 border-b border-ocean-100 pb-3">
            <span className="grid size-10 place-items-center rounded-xl bg-ocean-950 text-white">
              <ShieldOff aria-hidden="true" className="size-5" />
            </span>
            <div>
              <h1 className="text-base font-black">Recuperar acesso MFA</h1>
              <p className="text-[11px] text-ocean-600">
                Confirme sua senha atual para desativar o autenticador perdido
              </p>
            </div>
          </div>

          {!token ? (
            <div className="mt-4 space-y-3">
              <p
                role="alert"
                className="rounded-xl border border-coral-200 bg-coral-50 p-3 text-xs font-semibold text-coral-900"
              >
                Link de recuperação incompleto. Solicite um novo link na tela de
                login após informar sua senha.
              </p>
              <Link
                to="/login"
                className="inline-flex h-10 w-full items-center justify-center rounded-xl bg-ocean-950 text-xs font-bold text-white hover:bg-ocean-900"
              >
                Ir para o login
              </Link>
            </div>
          ) : (
            <form onSubmit={handleSubmit} className="mt-4 grid gap-3">
              {error ? (
                <p
                  role="alert"
                  className="rounded-xl border border-coral-200 bg-coral-50 p-2.5 text-xs font-semibold text-coral-900"
                >
                  {error}
                </p>
              ) : null}

              <div>
                <label
                  htmlFor="mfa-recovery-password"
                  className="block text-xs font-bold text-ocean-950"
                >
                  Senha atual da conta
                </label>
                <div className="relative mt-1">
                  <input
                    id="mfa-recovery-password"
                    type={showPassword ? "text" : "password"}
                    required
                    autoComplete="current-password"
                    value={currentPassword}
                    onChange={(event) => setCurrentPassword(event.target.value)}
                    placeholder="Digite sua senha atual"
                    className="h-10 w-full rounded-xl border border-ocean-200 bg-white pr-10 pl-3 text-sm text-ocean-950 focus:border-ocean-600 focus:outline-none"
                  />
                  <button
                    type="button"
                    onClick={() => setShowPassword((value) => !value)}
                    aria-label={
                      showPassword ? "Ocultar senha" : "Mostrar senha"
                    }
                    className="absolute top-1/2 right-2 -translate-y-1/2 rounded-lg p-1.5 text-ocean-600 hover:bg-ocean-50"
                  >
                    {showPassword ? (
                      <EyeOff aria-hidden="true" className="size-4" />
                    ) : (
                      <Eye aria-hidden="true" className="size-4" />
                    )}
                  </button>
                </div>
              </div>

              <button
                type="submit"
                disabled={submitting}
                className="mt-1 inline-flex h-11 items-center justify-center gap-1.5 rounded-xl bg-ocean-950 text-sm font-bold text-white transition hover:bg-ocean-900 disabled:opacity-60"
              >
                {submitting ? (
                  <Loader2 aria-hidden="true" className="size-4 animate-spin" />
                ) : (
                  <ShieldOff aria-hidden="true" className="size-4" />
                )}
                {submitting ? "Desativando MFA..." : "Desativar MFA e entrar"}
              </button>
            </form>
          )}
        </section>
      </main>
    </div>
  );
}

function recoveryErrorMessage(cause: unknown): string {
  if (cause instanceof ApiError) {
    return (
      cause.problem?.detail ??
      "Não foi possível confirmar a recuperação. Verifique a senha ou solicite um novo link."
    );
  }
  return "Sem conexão com o servidor. Tente novamente.";
}
