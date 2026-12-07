<link rel="stylesheet" href="manual-style.css">

<div class="manual-hero" align="center">
  <img src="img/logo-maraberto.png" alt="Logo MarAberto" width="200">
  <h1>Manual da Administração / TI</h1>
  <p>Gestão de usuários, credenciais temporárias, MFA, trilha de auditoria e operação segura</p>
  <div class="manual-badges">
    <span class="badge">Versão 1.2.0</span>
    <span class="badge">Perfil ADMIN</span>
    <span class="badge">Painel Web Exclusivo (/admin)</span>
  </div>
</div>

---

## 1. O que a TI / Administração PODE e NÃO PODE fazer

| Funcionalidade | Pode fazer? | Observação |
| :--- | :---: | :--- |
| Cadastrar novos operadores (`LIFEGUARD`, `COORDINATOR`, `ADMIN`) | **Sim** | Gera **senha temporária** válida por 24 h com troca obrigatória no 1º login. |
| Editar dados cadastrais, papel e escopo territorial de usuários | **Sim** | Pode restringir coordenadores a praias específicas (`user_beach_scopes`). |
| Ativar e **desativar** contas de operadores | **Sim** | Desativar revoga imediatamente sessões/tokens JWT ativos. |
| **Excluir fisicamente** usuários do banco | **Não** | Proibido por regra de auditoria (ADR-027) — use sempre **Desativar** para preservar o histórico de ocorrências e sinalizações. |
| Resetar senha (gerando nova senha temporária) e resetar MFA | **Sim** | Todas as ações geram registro imutável na trilha de auditoria. |
| Pesquisar e auditar a **Trilha de Auditoria** (`/admin/auditoria`) | **Sim** | Tabela append-only encadeada por hash; filtra por `traceId`, ator, ação e período. |
| Alterar ou apagar registros da trilha de auditoria | **Não** | Trilha estritamente *append-only* (RNF06). |
| Acessar endpoints técnicos (`/actuator/**`) | **Sim** | `/actuator/health` e `/actuator/info` são públicos; demais métricas exigem `ADMIN`. |

---

## 2. Primeiro Acesso (Bootstrap Administrativo)

Em instalações novas sem nenhum administrador ativo, o sistema pode criar uma conta inicial (`admin` / `admin`) com **`must_change_password = true`**:
1. Acesse `/entrar` e autentique-se com as credenciais iniciais.
2. Defina imediatamente uma senha definitiva forte (mínimo de 12 caracteres) na tela de troca obrigatória.
3. Recomenda-se ativar o **MFA (TOTP)** no seu perfil e guardar os 8 códigos de recuperação em local seguro.

---

## 3. Administração de Usuários (`/admin/usuarios`)

### 3.1. Cadastrar Novo Operador
1. Acesse **Usuários** (`/admin/usuarios`) e clique em **Novo usuário**.
2. Informe nome completo, e-mail, CPF, matrícula (quando operacional) e o **perfil** (`LIFEGUARD`, `COORDINATOR` ou `ADMIN`).
3. Ao confirmar, o sistema exibe uma **senha temporária** (exibida uma única vez, com validade de 24 h). Entregue-a por canal seguro ao operador — no primeiro login ele será obrigado a criar sua própria senha.

### 3.2. Desativação e Reset de Acesso
- **Desativar conta:** bloqueia o login imediatamente e revoga os tokens ativos na blacklist JWT, sem apagar o histórico de ações do operador.
- **Resetar senha:** gera nova senha temporária de 24 h e revoga sessões anteriores.
- **Resetar MFA:** disponível caso o operador perca o aparelho autenticador e os códigos de recuperação.

<div class="figure-card" align="center">
  <img src="img/web-admin-inicial.png" alt="Painel administrativo de usuários" width="620">
  <p class="figure-caption"><em>Figura 1 — Tela de administração de usuários (/admin/usuarios).</em></p>
</div>

---

## 4. Trilha de Auditoria (`/admin/auditoria`)

Toda ação sensível (criação/alteração/desativação de usuários, resets de senha/MFA, alterações em zonas de risco, encerramento de ocorrências e acessos administrativos) é gravada na tabela `audit_log` com encadeamento criptográfico (hash).

1. Acesse **Auditoria** (`/admin/auditoria`).
2. Utilize os filtros (`traceId`, ator, ação, período) para investigar incidentes.
3. **LGPD:** nenhum dado pessoal em claro (CPF, telefone de vítima) ou coordenada de operador é exposto em logs ou na trilha de auditoria.

---

## 5. Checklist de Operação Segura para TI

<div class="callout callout-success">
  <ul>
    <li>Em produção (<code>SPRING_PROFILES_ACTIVE=prod</code>), mantenha <code>SWAGGER</code> desligado, <code>IDENTITY_DEV_SEED=false</code> e defina segredos exclusivos fora do repositório (<code>JWT_SECRET</code>, <code>CRYPTO_MASTER_KEY</code>, credenciais PostgreSQL/S3/FCM).</li>
    <li>Configure <code>TRUSTED_PROXY_REGEX</code> para o proxy reverso (Nginx) garantir a leitura segura de IP nos rate limits.</li>
    <li>Monitore <code>/actuator/health</code> e alertas operacionais de log (<code>ALERTA OPERACIONAL</code> em escalonamento SOS sem coordenador ativo).</li>
    <li>Mantenha backups criptografados do PostgreSQL + PostGIS e do bucket S3 (Garage).</li>
  </ul>
</div>
