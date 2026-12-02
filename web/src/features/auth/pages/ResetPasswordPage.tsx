import { useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router-dom";
import { ArrowLeft, Eye, EyeOff, KeyRound, Loader2 } from "lucide-react";
import { confirmPasswordReset } from "@/features/auth/api";
import { ApiError } from "@/shared/lib/api-client";

const MIN_PASSWORD_LENGTH = 12;

/**
 * Redefinição de senha via token enviado por e-mail (`/redefinir-senha?token=...`).
 *
 * <p>Não desabilita o MFA: caso o usuário tenha autenticação em dois fatores
 * configurada, ela continua sendo exigida no login seguinte.
 */
export function ResetPasswordPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const token = (searchParams.get("token") ?? "").trim();

  const [newPassword, setNewPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (submitting || !token) return;

    if (newPassword.length < MIN_PASSWORD_LENGTH) {
      setError("A nova senha deve ter pelo menos 12 caracteres.");
      return;
    }
    if (newPassword !== confirmPassword) {
      setError("As senhas não coincidem.");
      return;
    }

    setError(null);
    setSubmitting(true);
    try {
      await confirmPasswordReset({ token, newPassword });
      navigate("/login?senha=redefinida", { replace: true });
    } catch (cause) {
      setError(resetErrorMessage(cause));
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
          <span className="text-base font-black tracking-tight">MarAberto</span>
        </Link>
        <Link
          to="/login"
          className="inline-flex items-center gap-1.5 rounded-xl border border-white/20 px-3 py-1.5 text-xs font-bold text-white/90 transition hover:bg-white/10"
        >
          <ArrowLeft aria-hidden="true" className="size-3.5" />
          Voltar ao login
        </Link>
      </header>

      <main className="flex flex-1 items-center justify-center px-4 pb-10">
        <section className="w-full max-w-md rounded-2xl border border-ocean-900/10 bg-white p-5 text-ocean-950 shadow-2xl sm:p-6">
          <div className="flex items-center gap-2.5 border-b border-ocean-100 pb-3">
            <span className="grid size-10 place-items-center rounded-xl bg-ocean-950 text-white">
              <KeyRound aria-hidden="true" className="size-5" />
            </span>
            <div>
              <h1 className="text-base font-black">Redefinir senha</h1>
              <p className="text-[11px] text-ocean-600">
                Escolha uma nova senha para sua conta operacional.
              </p>
            </div>
          </div>

          {!token ? (
            <div className="mt-4 grid gap-3">
              <p
                role="alert"
                className="rounded-xl border border-coral-200 bg-coral-50 p-3 text-xs font-semibold text-coral-900"
              >
                Link de redefinição inválido ou incompleto. Solicite um novo link
                na tela de login.
              </p>
              <Link
                to="/login"
                className="inline-flex h-10 items-center justify-center rounded-xl bg-ocean-950 px-4 text-xs font-bold text-white transition hover:bg-ocean-900"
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
                  htmlFor="reset-new-password"
                  className="block text-xs font-bold text-ocean-950"
                >
                  Nova senha
                </label>
                <div className="relative mt-1">
                  <input
                    id="reset-new-password"
                    type={showPassword ? "text" : "password"}
                    required
                    minLength={MIN_PASSWORD_LENGTH}
                    maxLength={200}
                    autoComplete="new-password"
                    value={newPassword}
                    onChange={(event) => setNewPassword(event.target.value)}
                    placeholder="Mínimo de 12 caracteres (letras e números)"
                    className="h-10 w-full rounded-xl border border-ocean-200 bg-white pl-3 pr-10 text-sm text-ocean-950 focus:border-ocean-600 focus:outline-none"
                  />
                  <button
                    type="button"
                    onClick={() => setShowPassword((value) => !value)}
                    aria-label={showPassword ? "Ocultar senha" : "Mostrar senha"}
                    aria-pressed={showPassword}
                    className="absolute right-1.5 top-1/2 grid size-8 -translate-y-1/2 place-items-center rounded-lg text-ocean-500 hover:bg-ocean-50 hover:text-ocean-800"
                  >
                    {showPassword ? (
                      <EyeOff aria-hidden="true" className="size-4" />
                    ) : (
                      <Eye aria-hidden="true" className="size-4" />
                    )}
                  </button>
                </div>
              </div>

              <div>
                <label
                  htmlFor="reset-confirm-password"
                  className="block text-xs font-bold text-ocean-950"
                >
                  Confirmar nova senha
                </label>
                <input
                  id="reset-confirm-password"
                  type={showPassword ? "text" : "password"}
                  required
                  minLength={MIN_PASSWORD_LENGTH}
                  maxLength={200}
                  autoComplete="new-password"
                  value={confirmPassword}
                  onChange={(event) => setConfirmPassword(event.target.value)}
                  placeholder="Repita a nova senha"
                  className="mt-1 h-10 w-full rounded-xl border border-ocean-200 bg-white px-3 text-sm text-ocean-950 focus:border-ocean-600 focus:outline-none"
                />
              </div>

              <button
                type="submit"
                disabled={submitting}
                className="mt-1 inline-flex h-11 items-center justify-center gap-1.5 rounded-xl bg-ocean-950 text-sm font-bold text-white transition hover:bg-ocean-900 disabled:opacity-60"
              >
                {submitting ? (
                  <Loader2
                    aria-hidden="true"
                    className="size-4 animate-spin"
                  />
                ) : (
                  <KeyRound aria-hidden="true" className="size-4" />
                )}
                {submitting ? "Salvando..." : "Salvar nova senha"}
              </button>
            </form>
          )}
        </section>
      </main>
    </div>
  );
}

function resetErrorMessage(cause: unknown): string {
  if (cause instanceof ApiError) {
    if (cause.network) {
      return "Sem conexão com o servidor. Tente novamente em instantes.";
    }
    return cause.problem?.detail ?? cause.message;
  }
  if (cause instanceof Error) {
    return cause.message;
  }
  return "Não foi possível redefinir a senha. Solicite um novo link.";
}
