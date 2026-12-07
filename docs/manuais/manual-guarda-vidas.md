<link rel="stylesheet" href="manual-style.css">

<div class="manual-hero" align="center">
  <img src="img/logo-maraberto.png" alt="Logo MarAberto" width="200">
  <h1>Manual do Guarda-Vidas</h1>
  <p>Guia operacional de campo: plantão, SOS, sinalização com fotos, postos, zonas de risco e ocorrências</p>
  <div class="manual-badges">
    <span class="badge">Versão 1.2.0</span>
    <span class="badge">Perfil LIFEGUARD</span>
    <span class="badge">App Mobile &amp; Painel Web (/operador)</span>
  </div>
</div>

---

## 1. O que o Guarda-Vidas PODE e NÃO PODE fazer

| Funcionalidade | Pode fazer? | Regra operacional / observação |
| :--- | :---: | :--- |
| Consultar mapa público, praias, postos e zonas de risco | **Sim** | Igual ao perfil civil. |
| Abrir, renovar, atualizar GPS e encerrar o **próprio plantão** | **Sim** | Pode abrir em posto fixo, base móvel ou **sem estrutura** (GPS obrigatório). |
| Receber, assumir (ACK) e encerrar chamados de **SOS** | **Sim** | Exige **plantão ativo**; só vê e encerra o que assumiu. |
| Lançar e encerrar **sinalizações (bandeiras)** com fotos | **Sim** | Exige **plantão ativo** na praia-alvo (ou raio de 1,5 km em plantão livre/base móvel). Encerrar exige ter lançado ou estar de plantão na mesma praia. |
| Registrar **lotação observada em campo** | **Sim** | Em 2 toques no painel de plantão; vale por 60 min no mapa público. |
| Cadastrar **base móvel** ou **posto fixo** com fotos e reposicionar | **Sim** | Pode criar, reposicionar e ativar/desativar sua estrutura (exige plantão ativo para posto fixo). |
| Criar, editar, confirmar e **ocultar/reativar zonas de risco** | **Sim** | Exige **plantão ativo**. |
| **Excluir definitivamente** zonas de risco | **Não** | Exclusivo da **Coordenação** e **TI**. |
| Registrar **ocorrências manuais** e encerrar as próprias | **Sim** | Vê apenas as ocorrências que ele mesmo atendeu/registrou. |
| Ver **ocorrências de outros guarda-vidas** ou mapa da equipe | **Não** | Exclusivo da **Coordenação** (`/gestao`). |
| Importar mapas KML/QGIS ou triar áreas não mapeadas | **Não** | Exclusivo da **Coordenação**. |
| Gerenciar usuários ou consultar trilha de auditoria | **Não** | Exclusivo da **TI / Administração** (`/admin`). |

---

## 2. Login e Segurança da Conta

1. No aplicativo mobile, toque no ícone de perfil (canto superior direito) ou na aba **Conta** → **Entrar na operação**. No navegador, acesse **Entrar** (`/entrar`).
2. Informe sua **matrícula ou e-mail** e sua **senha**.
3. Se for o primeiro acesso com senha temporária emitida pela TI, o sistema exigirá a **troca obrigatória de senha** antes de liberar o console.
4. Se o **MFA (autenticação em dois fatores)** estiver ativo, informe o código de 6 dígitos do seu aplicativo autenticador (ou um código de recuperação).

<div class="figure-card" align="center">
  <img src="img/mobile-operador-login.jpeg" alt="Tela de login do guarda-vidas no smartphone" width="240">
  <p class="figure-caption"><em>Figura 1 — Tela de login operacional no aplicativo mobile.</em></p>
</div>

---

## 3. Gerenciando o Plantão e Atendendo Chamados SOS

<div class="callout callout-danger">
  <p><strong>Importante:</strong> Fora de plantão você <strong>não recebe chamados de SOS</strong> e não pode lançar sinalizações nem alterar zonas de risco.</p>
</div>

1. Na aba **SOS / Plantão**, toque em **Entrar de plantão**.
2. Escolha onde está atuando: **Posto fixo**, **Base móvel** ou **Sem estrutura** (lendo o GPS atual).
3. Toque em **Abrir plantão**. No Android, uma notificação fixa (*"Plantão MarAberto ativo"*) mantém o lease de 15 min e a posição atualizados mesmo com a tela apagada.
4. **Informar lotação observada:** toque em **Informar lotação observada**, selecione a praia e escolha entre *Baixa*, *Moderada*, *Alta* ou *Muito alta*.
5. Ao receber um **SOS**, o celular dispara alarme sonoro/vibração em tela cheia; toque em **Assumir chamado (ACK)** e, ao finalizar o resgate, encerre na própria tela do SOS.

<div class="figure-card" align="center">
  <img src="img/mobile-operador-sos.jpeg" alt="Plantão e fila SOS no smartphone" width="240">
  <p class="figure-caption"><em>Figura 2 — Painel de plantão ativo e fila de chamados SOS no smartphone.</em></p>
</div>

<div class="figure-card" align="center">
  <img src="img/web-operador-sos.png" alt="Plantão e fila SOS no navegador" width="620">
  <p class="figure-caption"><em>Figura 3 — Console de plantão e fila de SOS no navegador (/operador).</em></p>
</div>

---

## 4. Lançamento de Sinalizações (Bandeiras) com Fotos

1. Acesse a aba **Sinalização** (com plantão aberto).
2. Escolha **Por praia/setor** ou **Pela minha localização atual (GPS)** (pontos fora do mapeamento vão para triagem da Coordenação).
3. Selecione a **cor da bandeira**, **validade** (6 h, 12 h ou 24 h) e **observação**.
4. Em **Fotos (opcional, até 3)**, anexe imagens pela **Galeria** ou **Câmera**.
5. Toque em **Lançar bandeira**.

<div class="figure-card" align="center">
  <img src="img/mobile-operador-bandeira.jpeg" alt="Sinalização com fotos no smartphone" width="240">
  <p class="figure-caption"><em>Figura 4 — Lançamento de bandeira com anexo de fotos no smartphone.</em></p>
</div>

<div class="figure-card" align="center">
  <img src="img/web-operador-bandeiras.png" alt="Sinalização no navegador" width="620">
  <p class="figure-caption"><em>Figura 5 — Gestão de sinalizações no navegador (/operador/sinalizacao).</em></p>
</div>

---

## 5. Postos Fixos e Bases Móveis (com Fotos)

1. Acesse **Postos e bases**.
2. Em **Nova estrutura**, escolha **Posto fixo** ou **Base móvel**, informe o nome, leia o **GPS** e anexe até **3 fotos** via **Galeria** ou **Câmera**.
3. Para estruturas existentes, utilize **Reposicionar (GPS)** ou **Desativar / Reativar**.

<div class="figure-card" align="center">
  <img src="img/mobile-operador-postos.jpeg" alt="Postos e bases no smartphone" width="240">
  <p class="figure-caption"><em>Figura 6 — Cadastro e manutenção de postos e bases no smartphone.</em></p>
</div>

<div class="figure-card" align="center">
  <img src="img/web-operador-postos.png" alt="Postos e bases no navegador" width="620">
  <p class="figure-caption"><em>Figura 7 — Gestão de postos e bases no navegador (/operador/postos).</em></p>
</div>

---

## 6. Zonas de Risco

1. Acesse **Zonas de risco** (com plantão ativo).
2. Você pode **Criar**, **Editar**, **Confirmar** em campo ou **Ocultar / Ativar** uma zona de risco.

<div class="callout">
  <p><strong>Atenção:</strong> A exclusão definitiva de zonas de risco não está disponível para guarda-vidas — use <strong>Ocultar</strong> e solicite exclusão à Coordenação quando necessário.</p>
</div>

<div class="figure-card" align="center">
  <img src="img/mobile-operador-zona.jpeg" alt="Zonas de risco no smartphone" width="240">
  <p class="figure-caption"><em>Figura 8 — Gestão de zonas de risco no smartphone (Editar, Confirmar e Ocultar/Ativar).</em></p>
</div>

<div class="figure-card" align="center">
  <img src="img/web-operador-zonas.png" alt="Zonas de risco no navegador" width="620">
  <p class="figure-caption"><em>Figura 9 — Gestão de zonas de risco no navegador (/operador/zonas-de-risco).</em></p>
</div>

---

## 7. Registro e Encerramento de Ocorrências

1. Acesse **Ocorrências** para consultar suas fichas ativas e encerradas ou registrar uma **Nova ocorrência manual** (193, rádio ou presencial).
2. No Android, ao abrir a ficha de uma ocorrência, a captura de tela é bloqueada (`FLAG_SECURE`) para proteger dados pessoais (LGPD) da vítima.
3. Preencha desfecho, relato e dados opcionais da vítima e toque em **Encerrar ocorrência**.

<div class="figure-card" align="center">
  <img src="img/mobile-operador-ocorrencia.jpeg" alt="Ocorrências no smartphone" width="240">
  <p class="figure-caption"><em>Figura 10 — Lista e registro de ocorrências no smartphone.</em></p>
</div>

<div class="figure-card" align="center">
  <img src="img/web-operador-ocorrencia.png" alt="Ocorrências no navegador" width="620">
  <p class="figure-caption"><em>Figura 11 — Gestão de ocorrências no navegador (/operador/ocorrencias).</em></p>
</div>
