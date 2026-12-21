import { lazy, Suspense, type ReactNode } from "react";
import { Navigate, Route, Routes } from "react-router-dom";
import { RootLayout } from "@/app/layout/RootLayout";
import { OperatorLayout } from "@/app/layout/OperatorLayout";
import { ManagementLayout } from "@/app/layout/ManagementLayout";
import { AdminLayout } from "@/app/layout/AdminLayout";
import { ProfileLayout } from "@/app/layout/ProfileLayout";
import { RequireRole } from "@/features/auth";

const HomePage = lazy(() =>
  import("@/app/pages/HomePage").then((m) => ({ default: m.HomePage })),
);
const AboutPage = lazy(() =>
  import("@/app/pages/AboutPage").then((m) => ({ default: m.AboutPage })),
);
const PrivacyPolicyPage = lazy(() =>
  import("@/app/pages/PrivacyPolicyPage").then((m) => ({
    default: m.PrivacyPolicyPage,
  })),
);
const NotFoundPage = lazy(() =>
  import("@/app/pages/NotFoundPage").then((m) => ({ default: m.NotFoundPage })),
);
const LoginPage = lazy(() =>
  import("@/features/auth/pages/LoginPage").then((m) => ({
    default: m.LoginPage,
  })),
);
const ResetPasswordPage = lazy(() =>
  import("@/features/auth/pages/ResetPasswordPage").then((m) => ({
    default: m.ResetPasswordPage,
  })),
);
const MfaRecoveryPage = lazy(() =>
  import("@/features/auth/pages/MfaRecoveryPage").then((m) => ({
    default: m.MfaRecoveryPage,
  })),
);
const ChangePasswordPage = lazy(() =>
  import("@/features/auth/pages/ChangePasswordPage").then((m) => ({
    default: m.ChangePasswordPage,
  })),
);
const ProfilePage = lazy(() =>
  import("@/features/auth/pages/ProfilePage").then((m) => ({
    default: m.ProfilePage,
  })),
);
const BeachesPage = lazy(() =>
  import("@/features/beaches/pages/BeachesPage").then((m) => ({
    default: m.BeachesPage,
  })),
);
const BeachDetailPage = lazy(() =>
  import("@/features/beaches/pages/BeachDetailPage").then((m) => ({
    default: m.BeachDetailPage,
  })),
);
const RiskZonesManagementPage = lazy(() =>
  import("@/features/beaches/pages/RiskZonesManagementPage").then((m) => ({
    default: m.RiskZonesManagementPage,
  })),
);
const SosPage = lazy(() =>
  import("@/features/sos/pages/SosPage").then((m) => ({ default: m.SosPage })),
);
const LifeguardsPage = lazy(() =>
  import("@/features/stations/pages/LifeguardsPage").then((m) => ({
    default: m.LifeguardsPage,
  })),
);
const LearnPage = lazy(() =>
  import("@/features/learn/pages/LearnPage").then((m) => ({
    default: m.LearnPage,
  })),
);

const OperatorSosPage = lazy(() =>
  import("@/features/operator/pages/OperatorSosPage").then((m) => ({
    default: m.OperatorSosPage,
  })),
);
const OperatorOccurrencesPage = lazy(() =>
  import("@/features/operator/pages/OperatorOccurrencesPage").then((m) => ({
    default: m.OperatorOccurrencesPage,
  })),
);
const OperatorSignalsPage = lazy(() =>
  import("@/features/operator/pages/OperatorSignalsPage").then((m) => ({
    default: m.OperatorSignalsPage,
  })),
);
const OperatorStationsPage = lazy(() =>
  import("@/features/operator/pages/OperatorStationsPage").then((m) => ({
    default: m.OperatorStationsPage,
  })),
);
const ImportMapPage = lazy(() =>
  import("@/features/management/pages/ImportMapPage").then((m) => ({
    default: m.ImportMapPage,
  })),
);
const ManagementAnalyticsPage = lazy(() =>
  import("@/features/management/pages/ManagementAnalyticsPage").then((m) => ({
    default: m.ManagementAnalyticsPage,
  })),
);
const ManagementSituationPage = lazy(() =>
  import("@/features/management/pages/ManagementSituationPage").then((m) => ({
    default: m.ManagementSituationPage,
  })),
);
const ManagementTeamPage = lazy(() =>
  import("@/features/management/pages/ManagementTeamPage").then((m) => ({
    default: m.ManagementTeamPage,
  })),
);
const ManagementStationsPage = lazy(() =>
  import("@/features/management/pages/ManagementStationsPage").then((m) => ({
    default: m.ManagementStationsPage,
  })),
);
const ManagementOccurrencesPage = lazy(() =>
  import("@/features/management/pages/ManagementOccurrencesPage").then((m) => ({
    default: m.ManagementOccurrencesPage,
  })),
);
const ManagementUnmappedSignalsPage = lazy(() =>
  import("@/features/management/pages/ManagementUnmappedSignalsPage").then(
    (m) => ({
      default: m.ManagementUnmappedSignalsPage,
    }),
  ),
);
const ManagementLearnPage = lazy(() =>
  import("@/features/management/pages/ManagementLearnPage").then((m) => ({
    default: m.ManagementLearnPage,
  })),
);
const AdminHomePage = lazy(() =>
  import("@/features/admin/pages/AdminHomePage").then((m) => ({
    default: m.AdminHomePage,
  })),
);
const AdminUsersPage = lazy(() =>
  import("@/features/admin/pages/AdminUsersPage").then((m) => ({
    default: m.AdminUsersPage,
  })),
);
const AdminStationsPage = lazy(() =>
  import("@/features/admin/pages/AdminStationsPage").then((m) => ({
    default: m.AdminStationsPage,
  })),
);
const AdminAuditPage = lazy(() =>
  import("@/features/admin/pages/AdminAuditPage").then((m) => ({
    default: m.AdminAuditPage,
  })),
);
const AdminWeatherPage = lazy(() =>
  import("@/features/admin/pages/AdminWeatherPage").then((m) => ({
    default: m.AdminWeatherPage,
  })),
);

function PageFallback() {
  return (
    <output className="block py-8 text-center text-sm font-semibold text-ocean-600">
      Carregando
    </output>
  );
}

function withFallback(node: ReactNode) {
  return <Suspense fallback={<PageFallback />}>{node}</Suspense>;
}

export function AppRoutes() {
  return (
    <Routes>
      {/* Login único: o papel decide a área de destino (ADR-009). */}
      <Route path="login" element={withFallback(<LoginPage />)} />
      <Route
        path="redefinir-senha"
        element={withFallback(<ResetPasswordPage />)}
      />
      <Route
        path="recuperar-mfa"
        element={withFallback(<MfaRecoveryPage />)}
      />

      {/* Troca obrigatória da senha temporária (ADR-027). */}
      <Route
        path="trocar-senha"
        element={
          <RequireRole roles={["LIFEGUARD", "COORDINATOR", "ADMIN"]}>
            {withFallback(<ChangePasswordPage />)}
          </RequireRole>
        }
      />

      {/* Perfil do usuário autenticado: dados, MFA e troca de senha. */}
      <Route
        path="perfil"
        element={
          <RequireRole roles={["LIFEGUARD", "COORDINATOR", "ADMIN"]}>
            <ProfileLayout>{withFallback(<ProfilePage />)}</ProfileLayout>
          </RequireRole>
        }
      />

      {/*
       * Áreas por perfil. A guarda é só UX: o servidor revalida papel e
       * escopo em toda chamada. Layouts ficam no app/ porque compõem a casca.
       */}
      <Route
        path="operador"
        element={
          <RequireRole roles={["LIFEGUARD"]}>
            <OperatorLayout />
          </RequireRole>
        }
      >
        <Route index element={withFallback(<OperatorSosPage />)} />
        <Route
          path="sinalizacao"
          element={withFallback(<OperatorSignalsPage />)}
        />
        <Route
          path="zonas-de-risco"
          element={withFallback(<RiskZonesManagementPage />)}
        />
        <Route
          path="ocorrencias"
          element={withFallback(<OperatorOccurrencesPage />)}
        />
        <Route path="postos" element={withFallback(<OperatorStationsPage />)} />
      </Route>

      <Route
        path="gestao"
        element={
          <RequireRole roles={["COORDINATOR"]}>
            <ManagementLayout />
          </RequireRole>
        }
      >
        {/* A home é o mapa de situação da coordenação (ADR-026). */}
        <Route index element={withFallback(<ManagementSituationPage />)} />
        <Route path="analytics" element={withFallback(<ManagementAnalyticsPage />)} />
        <Route path="importar" element={withFallback(<ImportMapPage />)} />
        <Route path="equipe" element={withFallback(<ManagementTeamPage />)} />
        <Route path="postos" element={withFallback(<ManagementStationsPage />)} />
        <Route
          path="zonas-de-risco"
          element={withFallback(<RiskZonesManagementPage />)}
        />
        <Route
          path="areas-nao-identificadas"
          element={withFallback(<ManagementUnmappedSignalsPage />)}
        />
        <Route
          path="ocorrencias"
          element={withFallback(<ManagementOccurrencesPage />)}
        />
        <Route
          path="aprender"
          element={withFallback(<ManagementLearnPage />)}
        />
      </Route>

      <Route
        path="admin"
        element={
          <RequireRole roles={["ADMIN"]}>
            <AdminLayout />
          </RequireRole>
        }
      >
        <Route index element={withFallback(<AdminHomePage />)} />
        <Route path="usuarios" element={withFallback(<AdminUsersPage />)} />
        <Route path="postos" element={withFallback(<AdminStationsPage />)} />
        <Route path="clima" element={withFallback(<AdminWeatherPage />)} />
        <Route path="auditoria" element={withFallback(<AdminAuditPage />)} />
      </Route>

      {/* Rotas públicas com o mapa em tela cheia e painel flutuante. */}
      <Route element={<RootLayout />}>
        <Route index element={withFallback(<HomePage />)} />
        <Route path="praias" element={withFallback(<BeachesPage />)} />
        <Route
          path="praias/:beachId"
          element={withFallback(<BeachDetailPage />)}
        />
        <Route path="sos" element={withFallback(<SosPage />)} />
        <Route
          path="guarda-vidas"
          element={withFallback(<LifeguardsPage />)}
        />
        {/*
         * A tábua de marés saiu da v1 (RF03/RF31 voltam em R2, sem provider
         * validado). O endereço antigo cai no mapa em vez de 404, e a feature
         * `tides` fica fora do bundle por não ter mais importador.
         */}
        <Route path="mares" element={<Navigate to="/" replace />} />
        <Route path="aprender" element={withFallback(<LearnPage />)} />
        <Route path="sobre" element={withFallback(<AboutPage />)} />
        <Route path="privacidade" element={withFallback(<PrivacyPolicyPage />)} />
        <Route path="*" element={withFallback(<NotFoundPage />)} />
      </Route>
    </Routes>
  );
}
