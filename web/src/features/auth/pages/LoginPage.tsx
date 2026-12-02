import { useEffect, useState } from "react";
import {
  Link,
  Navigate,
  useNavigate,
  useSearchParams,
} from "react-router-dom";
import {
  ArrowLeft,
  Eye,
  EyeOff,
  Loader2,
  Lock,
  ShieldCheck,
  User,
} from "lucide-react";
import { ApiError } from "@/shared/lib/api-client";
import {
  loginRequest,
  passwordResetStatusRequest,
  requestMfaRecoveryRequest,
  requestPasswordReset,
  verifyMfaRequest,
} from "@/features/auth/api";
import {
  DEMO_ACCOUNTS,
  DEMO_AUTH_ENABLED,
  demoLogin,
} from "@/features/auth/demo";
import {
  ROLE_LABEL,
  resolvePostLoginTarget,
} from "@/features/auth/lib/role-home";
import { useAuthSession } from "@/features/auth/session";
import type { AuthSession } from "@/features/auth/types";

/**
 * Login único (`/login`) para as três áreas. O papel decide o destino:
 * guarda-vidas → `/operador`, coordenação → `/gestao`, TI → `/admin`.
 * `next` só aceita caminho interno de retorno pós-login.
 */
export function LoginPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const status = useAuthSession((state) => state.status);
  const user = useAuthSession((state) => state.user);
  const loginRedirect = useAuthSession((state) => state.loginRedirect);
  const setSession = useAuthSession((state) => state.setSession);
  const clearLoginRedirect = useAuthSession(
    (state) => state.clearLoginRedirect,
  );

  const [identifier, setIdentifier] = useState("");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [mfaChallengeToken, setMfaChallengeToken] = useState<string | null>(
    null,
  );
  const [mfaCode, setMfaCode] = useState("");
  const [trustDevice, setTrustDevice] = useState(false);
  const [mfaRecoverySent, setMfaRecoverySent] = useState(false);
  const [mfaRecoveryBusy, setMfaRecoveryBusy] = useState(false);
  const [passwordResetEnabled, setPasswordResetEnabled] = useState(false);
  const [forgotMode, setForgotMode] = useState(false);
  const [resetEmail, setResetEmail] = useState("");
  const [resetSent, setResetSent] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const next = searchParams.get("next");
  const senhaParam = searchParams.get("senha");
  const passwordChanged = senhaParam === "alterada";
  const passwordReset = senhaParam === "redefinida";
  const mfaRecovered = searchParams.get("mfa") === "recuperado";

  useEffect(() => {
    if (DEMO_AUTH_ENABLED) return;
    let active = true;
    passwordResetStatusRequest()
      .then((enabled) => {
        if (active) {
          setPasswordResetEnabled(enabled);
        }
      })
      .catch(() => undefined);
    return () => {
      active = false;
    };
  }, []);

  useEffect(() => {
    if (loginRedirect) {
      clearLoginRedirect();
    }
  }, [loginRedirect, clearLoginRedirect]);

  // Já autenticado: não faz sentido mostrar o formulário de novo.
  if (status === "authenticated" && user) {
    return <Navigate to={resolvePostLoginTarget(user, next)} replace />;
  }

  const finishLogin = (session: AuthSession) => {
    setSession(session);
    navigate(resolvePostLoginTarget(session.user, next), { replace: true });
  };

  const authenticate = async () => {
    if (mfaChallengeToken) {
      finishLogin(
        await verifyMfaRequest({
          challengeToken: mfaChallengeToken,
          code: mfaCode.trim(),
          trustDevice,
        }),
      );
      return;
    }
    if (DEMO_AUTH_ENABLED) {
      finishLogin(demoLogin({ identifier, password }));
      return;
    }
    const outcome = await loginRequest({ identifier, password });
    if (outcome.kind === "mfa_required") {
      setMfaChallengeToken(outcome.challengeToken);
      setMfaCode("");
      return;
    }
    finishLogin(outcome.session);
  };

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (submitting) return;

    setError(null);
    setSubmitting(true);

    try {
      if (forgotMode) {
        await requestPasswordReset(resetEmail.trim());
        setResetSent(true);
      } else {
        await authenticate();
      }
    } catch (cause) {
      setError(loginErrorMessage(cause));
    } finally {
      setSubmitting(false);
    }
  };

  const handleRequestMfaRecovery = async () => {
    if (!mfaChallengeToken || mfaRecoveryBusy) return;
    setError(null);
    setMfaRecoveryBusy(true);
    try {
      await requestMfaRecoveryRequest(mfaChallengeToken);
      setMfaRecoverySent(true);
    } catch (cause) {
      setError(loginErrorMessage(cause));
    } finally {
      setMfaRecoveryBusy(false);
    }
  };

  const exitForgotMode = () => {
    setForgotMode(false);
    setResetSent(false);
    setError(null);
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
          to="/"
          className="inline-flex items-center gap-1.5 rounded-xl border border-white/20 px-3 py-1.5 text-xs font-bold text-white/90 transition hover:bg-white/10"
        >
          <ArrowLeft aria-hidden="true" className="size-3.5" />
          Voltar ao mapa
        </Link>
      </header>

      <main className="flex flex-1 items-center justify-center px-4 pb-10">
        <div
          className={
            DEMO_AUTH_ENABLED
              ? "grid w-full max-w-3xl gap-4 md:grid-cols-[1fr_0.9fr]"
              : "w-full max-w-md"
          }
        >
          <section className="rounded-2xl border border-ocean-900/10 bg-white p-5 text-ocean-950 shadow-2xl sm:p-6">
            <div className="flex items-center gap-2.5 border-b border-ocean-100 pb-3">
              <span className="grid size-10 place-items-center rounded-xl bg-ocean-950 text-white">
                <ShieldCheck aria-hidden="true" className="size-5" />
              </span>
              <div>
                <h1 className="text-base font-black">Acesso restrito</h1>
                <p className="text-[11px] text-ocean-600">
                  Operação, gestão e administração do MarAberto
                </p>
              </div>
            </div>

            <form onSubmit={handleSubmit} className="mt-4 grid gap-3">
              <LoginStatusBanners
                error={error}
                passwordChanged={passwordChanged}
                passwordReset={passwordReset}
                mfaRecovered={mfaRecovered}
              />

              <LoginStepFields
                forgotMode={forgotMode}
                resetEmail={resetEmail}
                resetSent={resetSent}
                onResetEmailChange={setResetEmail}
                onExitForgotMode={exitForgotMode}
                mfaChallengeToken={mfaChallengeToken}
                mfaCode={mfaCode}
                trustDevice={trustDevice}
                passwordResetEnabled={passwordResetEnabled}
                mfaRecoverySent={mfaRecoverySent}
                mfaRecoveryBusy={mfaRecoveryBusy}
                onMfaCodeChange={setMfaCode}
                onTrustDeviceChange={setTrustDevice}
                onRequestMfaRecovery={() => void handleRequestMfaRecovery()}
                onBackFromMfa={() => {
                  setMfaChallengeToken(null);
                  setMfaCode("");
                  setTrustDevice(false);
                  setMfaRecoverySent(false);
                  setError(null);
                }}
                identifier={identifier}
                password={password}
                showPassword={showPassword}
                onIdentifierChange={setIdentifier}
                onPasswordChange={setPassword}
                onToggleShowPassword={() => setShowPassword((value) => !value)}
                onForgotPassword={() => {
                  setForgotMode(true);
                  setResetSent(false);
                  setError(null);
                }}
              />

              <LoginSubmitButton
                hidden={forgotMode && resetSent}
                forgotMode={forgotMode}
                submitting={submitting}
              />

              <p className="text-[11px] leading-relaxed text-ocean-600">
                A sessão fica apenas na memória deste navegador. Em emergência,
                ligue <strong>193</strong>: o MarAberto é apoio, não substitui o
                acionamento oficial.
              </p>
            </form>
          </section>

          {DEMO_AUTH_ENABLED ? (
            <aside className="rounded-2xl border border-white/10 bg-white/5 p-5 text-white/90 backdrop-blur sm:p-6">
              <DemoAccounts
                onPick={(accountIdentifier, accountPassword) => {
                  setIdentifier(accountIdentifier);
                  setPassword(accountPassword);
                  setError(null);
                }}
              />
            </aside>
          ) : null}
        </div>
      </main>
    </div>
  );
}

function LoginStatusBanners({
  error,
  passwordChanged,
  passwordReset,
  mfaRecovered,
}: {
  readonly error: string | null;
  readonly passwordChanged: boolean;
  readonly passwordReset: boolean;
  readonly mfaRecovered: boolean;
}) {
  return (
    <>
      {error ? (
        <p
          role="alert"
          className="rounded-xl border border-coral-200 bg-coral-50 p-2.5 text-xs font-semibold text-coral-900"
        >
          {error}
        </p>
      ) : null}

      {passwordChanged ? (
        <output className="block rounded-xl border border-emerald-200 bg-emerald-50 p-2.5 text-xs font-semibold text-emerald-900">
          Senha alterada. Entre novamente com a senha definitiva.
        </output>
      ) : null}

      {passwordReset ? (
        <output className="block rounded-xl border border-emerald-200 bg-emerald-50 p-2.5 text-xs font-semibold text-emerald-900">
          Senha redefinida. Entre com a nova senha (seu MFA permanece ativo, se
          configurado).
        </output>
      ) : null}

      {mfaRecovered ? (
        <output className="block rounded-xl border border-emerald-200 bg-emerald-50 p-2.5 text-xs font-semibold text-emerald-900">
          MFA desativado com sucesso. Entre com seu usuário e senha e, se
          desejar, configure um novo autenticador no perfil.
        </output>
      ) : null}
    </>
  );
}

function LoginStepFields({
  forgotMode,
  resetEmail,
  resetSent,
  onResetEmailChange,
  onExitForgotMode,
  mfaChallengeToken,
  mfaCode,
  trustDevice,
  passwordResetEnabled,
  mfaRecoverySent,
  mfaRecoveryBusy,
  onMfaCodeChange,
  onTrustDeviceChange,
  onRequestMfaRecovery,
  onBackFromMfa,
  identifier,
  password,
  showPassword,
  onIdentifierChange,
  onPasswordChange,
  onToggleShowPassword,
  onForgotPassword,
}: {
  readonly forgotMode: boolean;
  readonly resetEmail: string;
  readonly resetSent: boolean;
  readonly onResetEmailChange: (value: string) => void;
  readonly onExitForgotMode: () => void;
  readonly mfaChallengeToken: string | null;
  readonly mfaCode: string;
  readonly trustDevice: boolean;
  readonly passwordResetEnabled: boolean;
  readonly mfaRecoverySent: boolean;
  readonly mfaRecoveryBusy: boolean;
  readonly onMfaCodeChange: (value: string) => void;
  readonly onTrustDeviceChange: (checked: boolean) => void;
  readonly onRequestMfaRecovery: () => void;
  readonly onBackFromMfa: () => void;
  readonly identifier: string;
  readonly password: string;
  readonly showPassword: boolean;
  readonly onIdentifierChange: (value: string) => void;
  readonly onPasswordChange: (value: string) => void;
  readonly onToggleShowPassword: () => void;
  readonly onForgotPassword: () => void;
}) {
  if (forgotMode) {
    return (
      <ForgotPasswordFields
        email={resetEmail}
        sent={resetSent}
        onEmailChange={onResetEmailChange}
        onBack={onExitForgotMode}
      />
    );
  }
  if (mfaChallengeToken) {
    return (
      <MfaChallengeFields
        code={mfaCode}
        trustDevice={trustDevice}
        emailRecoveryEnabled={passwordResetEnabled}
        recoverySent={mfaRecoverySent}
        recoveryBusy={mfaRecoveryBusy}
        onChange={onMfaCodeChange}
        onTrustDeviceChange={onTrustDeviceChange}
        onRequestEmailRecovery={onRequestMfaRecovery}
        onBack={onBackFromMfa}
      />
    );
  }
  return (
    <CredentialsFields
      identifier={identifier}
      password={password}
      showPassword={showPassword}
      passwordResetEnabled={passwordResetEnabled}
      onIdentifierChange={onIdentifierChange}
      onPasswordChange={onPasswordChange}
      onToggleShowPassword={onToggleShowPassword}
      onForgotPassword={onForgotPassword}
    />
  );
}

function resolveSubmitLabel(forgotMode: boolean, submitting: boolean): string {
  if (forgotMode) {
    return submitting ? "Enviando..." : "Enviar link de redefinição";
  }
  return submitting ? "Entrando..." : "Entrar";
}

function LoginSubmitButton({
  hidden,
  forgotMode,
  submitting,
}: {
  readonly hidden: boolean;
  readonly forgotMode: boolean;
  readonly submitting: boolean;
}) {
  if (hidden) return null;
  return (
    <button
      type="submit"
      disabled={submitting}
      className="mt-1 inline-flex h-11 items-center justify-center gap-1.5 rounded-xl bg-ocean-950 text-sm font-bold text-white transition hover:bg-ocean-900 disabled:opacity-60"
    >
      {submitting ? (
        <Loader2 aria-hidden="true" className="size-4 animate-spin" />
      ) : (
        <ShieldCheck aria-hidden="true" className="size-4" />
      )}
      {resolveSubmitLabel(forgotMode, submitting)}
    </button>
  );
}

function MfaRecoverySection({
  emailRecoveryEnabled,
  recoverySent,
  recoveryBusy,
  onRequestEmailRecovery,
}: {
  readonly emailRecoveryEnabled: boolean;
  readonly recoverySent: boolean;
  readonly recoveryBusy: boolean;
  readonly onRequestEmailRecovery: () => void;
}) {
  if (recoverySent) {
    return (
      <output className="mt-2 block rounded-xl border border-emerald-200 bg-emerald-50 p-2.5 text-xs font-semibold text-emerald-900">
        Enviamos um link de recuperação de MFA para o e-mail da sua conta. Acesse
        o link e confirme sua senha atual para desativar o autenticador.
      </output>
    );
  }
  if (!emailRecoveryEnabled) return null;
  return (
    <button
      type="button"
      disabled={recoveryBusy}
      onClick={onRequestEmailRecovery}
      className="mt-2 block text-xs font-semibold text-ocean-700 underline hover:text-ocean-950 disabled:opacity-60"
    >
      {recoveryBusy
        ? "Enviando e-mail de recuperação..."
        : "Perdi o autenticador e os códigos — recuperar por e-mail"}
    </button>
  );
}

function MfaChallengeFields({
  code,
  trustDevice,
  emailRecoveryEnabled,
  recoverySent,
  recoveryBusy,
  onChange,
  onTrustDeviceChange,
  onRequestEmailRecovery,
  onBack,
}: {
  readonly code: string;
  readonly trustDevice: boolean;
  readonly emailRecoveryEnabled: boolean;
  readonly recoverySent: boolean;
  readonly recoveryBusy: boolean;
  readonly onChange: (value: string) => void;
  readonly onTrustDeviceChange: (checked: boolean) => void;
  readonly onRequestEmailRecovery: () => void;
  readonly onBack: () => void;
}) {
  return (
    <div>
      <label
        htmlFor="login-mfa-code"
        className="block text-xs font-bold text-ocean-950"
      >
        Código do autenticador (6 dígitos) ou código de recuperação
      </label>
      <input
        id="login-mfa-code"
        type="text"
        required
        autoComplete="one-time-code"
        inputMode="text"
        maxLength={32}
        value={code}
        onChange={(event) => onChange(event.target.value)}
        placeholder="Ex.: 123456 ou ABCD-EFGH"
        className="mt-1 h-10 w-full rounded-xl border border-ocean-200 bg-white px-3 font-mono text-sm tracking-wider text-ocean-950 focus:border-ocean-600 focus:outline-none"
      />
      <label className="mt-2.5 flex items-center gap-2 text-xs font-medium text-ocean-800">
        <input
          type="checkbox"
          checked={trustDevice}
          onChange={(event) => onTrustDeviceChange(event.target.checked)}
          className="size-4 rounded border-ocean-300 text-ocean-950 focus:ring-ocean-600"
        />
        <span>Confiar neste dispositivo por 30 dias</span>
      </label>
      <p className="mt-2 text-[11px] leading-snug text-ocean-600">
        Perdeu o autenticador? Informe um dos códigos de recuperação de 8
        caracteres (ex.: <code>ABCD-EFGH</code>) ou solicite o reset à TI.
      </p>
      <MfaRecoverySection
        emailRecoveryEnabled={emailRecoveryEnabled}
        recoverySent={recoverySent}
        recoveryBusy={recoveryBusy}
        onRequestEmailRecovery={onRequestEmailRecovery}
      />
      <button
        type="button"
        onClick={onBack}
        className="mt-2 text-xs font-semibold text-ocean-700 underline hover:text-ocean-950"
      >
        Voltar para usuário e senha
      </button>
    </div>
  );
}

function ForgotPasswordFields({
  email,
  sent,
  onEmailChange,
  onBack,
}: {
  readonly email: string;
  readonly sent: boolean;
  readonly onEmailChange: (value: string) => void;
  readonly onBack: () => void;
}) {
  return (
    <div className="grid gap-3">
      {sent ? (
        <output className="block rounded-xl border border-emerald-200 bg-emerald-50 p-3 text-xs leading-relaxed text-emerald-900">
          Se o e-mail estiver cadastrado, enviaremos um link para redefinir sua
          senha. Caso utilize MFA, ele continuará ativo após a troca.
        </output>
      ) : (
        <div>
          <label
            htmlFor="login-reset-email"
            className="block text-xs font-bold text-ocean-950"
          >
            E-mail cadastrado
          </label>
          <input
            id="login-reset-email"
            type="email"
            required
            autoComplete="email"
            maxLength={160}
            value={email}
            onChange={(event) => onEmailChange(event.target.value)}
            placeholder="nome@cbm.gov.br"
            className="mt-1 h-10 w-full rounded-xl border border-ocean-200 bg-white px-3 text-sm text-ocean-950 focus:border-ocean-600 focus:outline-none"
          />
          <p className="mt-1.5 text-[11px] leading-relaxed text-ocean-600">
            O link expira em alguns minutos. A redefinição por e-mail não
            desabilita o segundo fator (MFA).
          </p>
        </div>
      )}
      <button
        type="button"
        onClick={onBack}
        className="justify-self-start text-xs font-semibold text-ocean-700 underline hover:text-ocean-950"
      >
        Voltar para o login
      </button>
    </div>
  );
}

function CredentialsFields({
  identifier,
  password,
  showPassword,
  passwordResetEnabled,
  onIdentifierChange,
  onPasswordChange,
  onToggleShowPassword,
  onForgotPassword,
}: {
  readonly identifier: string;
  readonly password: string;
  readonly showPassword: boolean;
  readonly passwordResetEnabled: boolean;
  readonly onIdentifierChange: (value: string) => void;
  readonly onPasswordChange: (value: string) => void;
  readonly onToggleShowPassword: () => void;
  readonly onForgotPassword: () => void;
}) {
  return (
    <>
      <div>
        <label
          htmlFor="login-identifier"
          className="block text-xs font-bold text-ocean-950"
        >
          Matrícula, e-mail ou usuário
        </label>
        <div className="relative mt-1">
          <User
            aria-hidden="true"
            className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-ocean-400"
          />
          <input
            id="login-identifier"
            type="text"
            required
            autoComplete="username"
            autoCapitalize="none"
            spellCheck={false}
            maxLength={120}
            value={identifier}
            onChange={(event) => onIdentifierChange(event.target.value)}
            placeholder="Ex.: admin, matrícula ou e-mail"
            className="h-10 w-full rounded-xl border border-ocean-200 bg-white pl-9 pr-3 text-sm text-ocean-950 focus:border-ocean-600 focus:outline-none"
          />
        </div>
      </div>

      <div>
        <label
          htmlFor="login-password"
          className="block text-xs font-bold text-ocean-950"
        >
          Senha
        </label>
        <div className="relative mt-1">
          <Lock
            aria-hidden="true"
            className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-ocean-400"
          />
          <input
            id="login-password"
            type={showPassword ? "text" : "password"}
            required
            autoComplete="current-password"
            maxLength={200}
            value={password}
            onChange={(event) => onPasswordChange(event.target.value)}
            placeholder="••••••••"
            className="h-10 w-full rounded-xl border border-ocean-200 bg-white pl-9 pr-10 text-sm text-ocean-950 focus:border-ocean-600 focus:outline-none"
          />
          <button
            type="button"
            onClick={onToggleShowPassword}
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
        {passwordResetEnabled ? (
          <div className="mt-1.5 flex justify-end">
            <button
              type="button"
              onClick={onForgotPassword}
              className="text-xs font-semibold text-ocean-700 underline hover:text-ocean-950"
            >
              Esqueci minha senha
            </button>
          </div>
        ) : null}
      </div>
    </>
  );
}

function loginErrorMessage(cause: unknown): string {
  if (cause instanceof ApiError) {
    if (cause.status === 401) {
      return "Credenciais inválidas. Confira o identificador e a senha.";
    }
    if (cause.status === 403) {
      if (cause.problem?.type.includes("temporary-password-expired")) {
        return (
          cause.problem.detail ??
          "A senha temporária expirou. Peça um novo reset à TI."
        );
      }
      return (
        cause.problem?.detail ??
        "Esta conta está inativa. Procure a coordenação ou a TI."
      );
    }
    if (cause.network) {
      return "Sem conexão com o servidor. Tente novamente em instantes.";
    }
    return cause.problem?.detail ?? cause.message;
  }
  if (cause instanceof Error) {
    return cause.message;
  }
  return "Não foi possível entrar. Tente novamente.";
}

interface DemoAccountsProps {
  readonly onPick: (identifier: string, password: string) => void;
}

function DemoAccounts({ onPick }: DemoAccountsProps) {
  return (
    <div className="mt-4 rounded-xl border border-amber-300/40 bg-amber-300/10 p-3">
      <p className="text-[11px] font-bold uppercase tracking-wider text-amber-200">
        Atalho de desenvolvimento
      </p>
      <p className="mt-1 text-[11px] leading-relaxed text-white/70">
        Preenche o formulário com uma conta local fictícia. Não envia nada ao
        servidor e só existe quando <code>VITE_DEMO_AUTH=true</code>.
      </p>
      <ul className="mt-2 grid gap-1.5">
        {DEMO_ACCOUNTS.map((account) => (
          <li key={account.identifier}>
            <button
              type="button"
              onClick={() => onPick(account.identifier, account.password)}
              className="flex w-full items-center justify-between gap-2 rounded-lg border border-white/15 bg-white/5 px-2.5 py-1.5 text-left text-[11px] font-semibold text-white/90 transition hover:bg-white/10"
            >
              <span>{ROLE_LABEL[account.user.role]}</span>
              <code className="text-white/60">{account.identifier}</code>
            </button>
          </li>
        ))}
      </ul>
      <p className="mt-2 text-[10px] text-white/50">
        Senha de demonstração: <code>demo1234</code>
      </p>
    </div>
  );
}
