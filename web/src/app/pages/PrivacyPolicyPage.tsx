import { Link } from "react-router-dom";
import {
  ArrowLeft,
  Bell,
  Database,
  FileCheck2,
  KeyRound,
  Lock,
  MapPin,
  ShieldAlert,
  ShieldCheck,
  Siren,
  Trash2,
} from "lucide-react";
import { Card, PageHeader } from "@/shared/components/Card";

export function PrivacyPolicyPage() {
  return (
    <div className="grid gap-3">
      <Link
        to="/sobre"
        className="inline-flex w-fit items-center gap-1.5 text-xs font-bold text-ocean-700 hover:text-ocean-950"
      >
        <ArrowLeft aria-hidden="true" className="size-3.5" />
        Voltar para Sobre
      </Link>

      <PageHeader
        title="Política de Privacidade e Segurança dos Dados"
        subtitle="Transparência no tratamento de dados, permissões do aparelho e conformidade com a LGPD e políticas da Google Play."
      />

      <Card>
        <h2 className="flex items-center gap-1.5 text-sm font-semibold text-ocean-950">
          <ShieldAlert aria-hidden="true" className="size-4 text-coral-600" />
          1. Finalidade e aviso operacional
        </h2>
        <p className="mt-1.5 text-xs leading-relaxed text-ocean-700">
          O <strong>MarAberto</strong> é uma plataforma open-source de apoio à
          segurança balnear que reúne bandeiramento, zonas de risco, postos de
          guarda-vidas e acionamento de SOS. Trata-se de uma ferramenta de apoio
          operacional e <strong>não substitui o atendimento oficial pelo 193</strong>{" "}
          nem a orientação presencial dos guarda-vidas.
        </p>
      </Card>

      <Card>
        <h2 className="flex items-center gap-1.5 text-sm font-semibold text-ocean-950">
          <MapPin aria-hidden="true" className="size-4 text-ocean-600" />
          2. Localização no mapa público
        </h2>
        <ul className="mt-1.5 grid gap-1.5 text-xs leading-relaxed text-ocean-700">
          <li>
            • <strong>Uso opcional e consentido:</strong> a consulta ao mapa é
            pública e não exige cadastro. A localização do aparelho só é lida em
            primeiro plano após consentimento explícito na interface.
          </li>
          <li>
            • <strong>Filtro de proximidade (30 km):</strong> quando autorizada,
            a coordenada é usada em memória para listar praias, postos,
            sinalizações e zonas de risco num raio de até 30 km, sem histórico
            nem rastreamento contínuo em segundo plano.
          </li>
          <li>
            • <strong>Ocupação anônima:</strong> com o consentimento ativo, o
            aplicativo pode enviar no máximo 1 amostra anônima por janela de 15
            minutos em memória para estimar o nível de ocupação por setor
            (exibição agregada apenas com k ≥ 5, sem identificação pessoal).
          </li>
        </ul>
      </Card>

      <Card>
        <h2 className="flex items-center gap-1.5 text-sm font-semibold text-ocean-950">
          <Siren aria-hidden="true" className="size-4 text-coral-600" />
          3. Chamado de SOS cidadão
        </h2>
        <p className="mt-1.5 text-xs leading-relaxed text-ocean-700">
          Ao acionar o SOS, a posição informada e os detalhes da ocorrência
          fornecidos pelo usuário são transmitidos por conexão criptografada
          (HTTPS/TLS) ao servidor do órgão responsável exclusivamente para
          despacho e atendimento pela equipe de salvamento. A localização do SOS
          nunca é gravada em <code>localStorage</code> ou{" "}
          <code>sessionStorage</code> do dispositivo.
        </p>
      </Card>

      <Card>
        <h2 className="flex items-center gap-1.5 text-sm font-semibold text-ocean-950">
          <KeyRound aria-hidden="true" className="size-4 text-ocean-600" />
          4. Acesso operacional e notificações
        </h2>
        <ul className="mt-1.5 grid gap-1.5 text-xs leading-relaxed text-ocean-700">
          <li>
            • <strong>Operadores autenticados:</strong> contas de guarda-vidas,
            coordenação e administração utilizam autenticação por token JWT em
            memória, cookie de atualização <code>HttpOnly; Secure; SameSite=Strict</code>{" "}
            e trilha de auditoria.
          </li>
          <li>
            • <strong>Posição de plantão:</strong> durante turno aberto, apenas
            a última posição operacional conhecida é mantida para coordenação do
            atendimento (ponto único, sem histórico contínuo de deslocamento).
          </li>
          <li>
            • <strong>Notificações push:</strong> quando habilitadas por
            operadores, o token de push (FCM/Web Push) é usado unicamente para
            entregar alertas de chamados SOS e ocorrências.
          </li>
        </ul>
      </Card>

      <Card>
        <h2 className="flex items-center gap-1.5 text-sm font-semibold text-ocean-950">
          <ShieldCheck aria-hidden="true" className="size-4 text-emerald-600" />
          5. Declaração de Segurança dos Dados (Google Play)
        </h2>
        <ul className="mt-1.5 grid gap-1.5 text-xs leading-relaxed text-ocean-700">
          <li>
            • <strong>Dados coletados — Banhistas (público):</strong> localização
            aproximada/precisa apenas quando consentida (em memória para busca
            de 30 km e envio ao SOS quando acionado pelo usuário).
          </li>
          <li>
            • <strong>Dados coletados — Operadores:</strong> nome, identificação
            funcional/e-mail, credenciais de acesso e token de notificação push
            (FCM) para despacho de emergências.
          </li>
          <li>
            • <strong>Dados em trânsito:</strong> 100% criptografados em
            trânsito via HTTPS/TLS e WSS.
          </li>
          <li>
            • <strong>Criptografia em repouso:</strong> dados pessoais sensíveis
            eventualmente registrados em ocorrências são cifrados no banco de
            dados com <strong>AES-256-GCM</strong> e indexação cega (HMAC);
            senhas usam hash <strong>Argon2id</strong>.
          </li>
          <li>
            • <strong>Compartilhamento com terceiros:</strong> não há venda de
            dados, publicidade, nem compartilhamento com corretores de dados.
          </li>
        </ul>
      </Card>

      <Card>
        <h2 className="flex items-center gap-1.5 text-sm font-semibold text-ocean-950">
          <Bell aria-hidden="true" className="size-4 text-ocean-600" />
          6. Permissões do aparelho e terceiros
        </h2>
        <ul className="mt-1.5 grid gap-1.5 text-xs leading-relaxed text-ocean-700">
          <li>
            • <strong>Localização (primeiro plano):</strong> usada para exibir
            praias e postos próximos e enviar coordenadas em chamados SOS. Não há
            coleta em segundo plano quando o app está fechado.
          </li>
          <li>
            • <strong>Notificações:</strong> usada apenas para alertas
            operacionais de guarda-vidas/coordenação em serviço.
          </li>
          <li>
            • <strong>Conteúdo educativo e mapas:</strong> vídeos da seção
            Aprender usam incorporação com privacidade aprimorada (
            <code>youtube-nocookie.com</code>) carregada somente após o clique.
          </li>
        </ul>
      </Card>

      <Card>
        <h2 className="flex items-center gap-1.5 text-sm font-semibold text-ocean-950">
          <Lock aria-hidden="true" className="size-4 text-ocean-600" />
          7. Retenção, exclusão e direitos do titular (LGPD)
        </h2>
        <ul className="mt-1.5 grid gap-1.5 text-xs leading-relaxed text-ocean-700">
          <li>
            • <strong>Retenção operacional:</strong> registros de ocorrências e
            auditoria seguem os prazos legais de guarda do órgão de salvamento
            aquático responsável pela instalação.
          </li>
          <li>
            • <strong>Exclusão e direitos (Lei nº 13.709/2018):</strong> o
            titular pode solicitar confirmação de tratamento, acesso, correção
            ou eliminação de dados pessoais diretamente junto ao órgão público
            operador da instância local do MarAberto.
          </li>
        </ul>
        <div className="mt-2.5 flex flex-wrap items-center justify-between gap-2 text-[11px] font-semibold text-ocean-600">
          <span className="flex items-center gap-1">
            <Database aria-hidden="true" className="size-3.5" />
            Sem rastreadores comerciais
          </span>
          <span className="flex items-center gap-1">
            <Trash2 aria-hidden="true" className="size-3.5" />
            Exclusão sob demanda ao órgão operador
          </span>
          <span className="flex items-center gap-1">
            <FileCheck2 aria-hidden="true" className="size-3.5" />
            Licença MIT
          </span>
        </div>
      </Card>
    </div>
  );
}
