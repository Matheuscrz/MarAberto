<link rel="stylesheet" href="manual-style.css">

<div class="manual-hero" align="center">
  <img src="img/logo-maraberto.png" alt="Logo MarAberto" width="200">
  <h1>Manual do Cidadão (Banhista)</h1>
  <p>Guia rápido para consulta de praias, bandeiras, postos de guarda-vidas, ocupação e SOS</p>
  <div class="manual-badges">
    <span class="badge">Versão 1.2.0</span>
    <span class="badge">Perfil Público</span>
    <span class="badge">Smartphone &amp; Navegador</span>
    <span class="badge">Open Source · Licença MIT</span>
  </div>
</div>

<div class="callout callout-danger">
  <p><strong>Aviso essencial de emergência:</strong> O <strong>MarAberto</strong> é uma ferramenta de apoio à prevenção e segurança balnear. <strong>Em emergência com risco de vida, ligue imediatamente para o 193 (Corpo de Bombeiros).</strong> O aplicativo não substitui o acionamento oficial nem a orientação presencial do guarda-vidas.</p>
</div>

---

## 1. Visão Geral

O MarAberto permite consultar, sem necessidade de criar conta ou informar dados pessoais:
- **Mapa interativo** de áreas de banho (praias, rios, lagoas e barragens) em um raio de 30 km;
- **Sinalizações vigentes** (cor das bandeiras e fotos registradas em campo);
- **Postos de guarda-vidas** fixos e bases móveis ativas (com localização, rota e fotos);
- **Zonas de risco** delimitadas (correntes de retorno, pedras/costões, fauna marinha);
- **Indicador aproximado de ocupação** por praia e setor;
- **Acionamento de SOS Cidadão** com envio rápido de localização e acompanhamento de atendimento.

---

## 2. Primeiro Acesso, Permissão e Mapa Inicial

Ao abrir o aplicativo pela primeira vez, você pode optar por ativar ou recusar a **coleta anônima de ocupação** (1 amostra a cada 15 min enquanto o app estiver aberto, sem cadastro e sem histórico). Em seguida, o mapa centraliza automaticamente na sua localização e exibe as áreas próximas, postos, bandeiras e zonas de risco.

<div class="figure-card" align="center">
  <img src="img/mobile-civil-permissao.jpeg" alt="Permissão de coleta anônima no smartphone" width="240">
  <p class="figure-caption"><em>Figura 1 — Solicitação opcional de consentimento para estimativa anônima de ocupação no smartphone.</em></p>
</div>

<div class="figure-card" align="center">
  <img src="img/mobile-civil-tela-inicial.jpeg" alt="Mapa inicial no smartphone" width="240">
  <p class="figure-caption"><em>Figura 2 — Tela inicial do aplicativo mobile com mapa centralizado, filtros, atalho 193 e botão SOS.</em></p>
</div>

<div class="figure-card" align="center">
  <img src="img/web-civil-inicial.png" alt="Mapa inicial no navegador" width="620">
  <p class="figure-caption"><em>Figura 3 — Mapa público no navegador com barra de busca, filtros de camadas, legenda e SOS.</em></p>
</div>

---

## 3. Consultando Praias, Setores e Ocupação

1. Toque em **Praias** na barra de navegação (ou busque pelo nome da praia, rio ou município).
2. Selecione uma área para visualizar a **demarcação no mapa** e abrir a **Ficha da Área de Banho**.
3. Na ficha você consulta:
   - **Previsão de ocupação:** indica se a faixa exibida é *Movimento no app* (amostras anônimas com mínimo de `k >= 5` aparelhos na janela de 15 min) ou *Lotação observada em campo* (informada diretamente por um guarda-vidas);
   - **Sinalizações vigentes** (bandeiras ativas na praia ou no setor);
   - **Áreas de risco** ativas;
   - **Setores mapeados**, para focar o setor exato no mapa.

<div class="figure-card" align="center">
  <img src="img/mobile-civil-praias.jpeg" alt="Lista de praias no smartphone" width="240">
  <p class="figure-caption"><em>Figura 4 — Lista de áreas de banho próximas no smartphone.</em></p>
</div>

<div class="figure-card" align="center">
  <img src="img/mobile-civil-praia-demarcada.jpeg" alt="Praia demarcada no mapa" width="240">
  <p class="figure-caption"><em>Figura 5 — Área de banho e setores demarcados em polígonos no mapa do smartphone.</em></p>
</div>

<div class="figure-card" align="center">
  <img src="img/mobile-civil-praia-dados.jpeg" alt="Ficha com dados da praia no smartphone" width="240">
  <p class="figure-caption"><em>Figura 6 — Ficha detalhada da praia no smartphone com ocupação, zonas de risco e setores.</em></p>
</div>

<div class="figure-card" align="center">
  <img src="img/web-civil-praias.png" alt="Lista de praias no navegador" width="620">
  <p class="figure-caption"><em>Figura 7 — Consulta de praias próximas no navegador.</em></p>
</div>

---

## 4. Entendendo as Sinalizações (Bandeiras)

Toque sobre qualquer ícone de bandeira no mapa para abrir a ficha da sinalização, com observações do guarda-vidas, validade e **fotos reais do local** quando anexadas.

| Cor da Bandeira | Significado | Orientação ao Banhista |
| :--- | :--- | :--- |
| **Verde** | Mar calmo / boas condições | Banho liberado com atenção normal. |
| **Amarela** | Atenção / mar moderado | Redobre cuidados, especialmente com crianças e pessoas sem prática. |
| **Vermelha** | Alto risco / correnteza forte | Evite entrar na água; alto risco de afogamento. |
| **Roxa** | Fauna marinha (caravelas, águas-vivas) | Evite contato com a água na área sinalizada. |
| **Preta** | Área interditada | Entrada na água proibida. |

<div class="figure-card" align="center">
  <img src="img/mobile-civil-bandeira.jpeg" alt="Ficha de bandeira com foto no smartphone" width="240">
  <p class="figure-caption"><em>Figura 8 — Detalhe de sinalização com foto real anexada no smartphone.</em></p>
</div>

<div class="figure-card" align="center">
  <img src="img/web-civil-bandeira.png" alt="Ficha de bandeira no navegador" width="620">
  <p class="figure-caption"><em>Figura 9 — Detalhe de sinalização no navegador.</em></p>
</div>

---

## 5. Postos de Guarda-Vidas e Bases Móveis

Na aba **Guarda-Vidas** (navegador) ou tocando nos ícones de boia/viatura no mapa, você encontra os postos fixos e bases móveis ativos, com distância aproximada, **fotos da estrutura** e o botão **Como chegar**.

<div class="figure-card" align="center">
  <img src="img/mobile-civil-posto.jpeg" alt="Ficha de posto com foto no smartphone" width="240">
  <p class="figure-caption"><em>Figura 10 — Ficha de posto de guarda-vidas com foto da estrutura e rota no smartphone.</em></p>
</div>

<div class="figure-card" align="center">
  <img src="img/web-civil-postos.png" alt="Postos de guarda-vidas no navegador" width="620">
  <p class="figure-caption"><em>Figura 11 — Lista e ficha de postos de guarda-vidas e bases móveis no navegador.</em></p>
</div>

---

## 6. Como Acionar o SOS Cidadão

<div class="callout callout-danger">
  <p><strong>Lembre-se:</strong> o SOS exige conexão com a internet e localização ativa. Se estiver sem sinal ou em risco imediato, <strong>ligue 193</strong>.</p>
</div>

1. Toque no botão vermelho **SOS**.
2. Leia o aviso e toque em **Confirmar envio de SOS** (no navegador, clique em **Usar minha localização** e depois em **Enviar SOS**).
3. O aplicativo envia sua posição em até **3 segundos** com a melhor leitura disponível e continua **refinando a precisão do GPS** em segundo plano.
4. Mantenha a tela aberta para acompanhar o retorno em tempo real (*Aguardando guarda-vidas*, *Guarda-vidas assumiu*, *Atendimento encerrado*).
5. A qualquer momento você pode tocar em **Ligar 193 (Bombeiros)**.

<div class="figure-card" align="center">
  <img src="img/mobile-civil-sos.jpeg" alt="Tela de SOS no smartphone" width="240">
  <p class="figure-caption"><em>Figura 12 — Modal de SOS no smartphone com envio rápido e atalho 193.</em></p>
</div>

<div class="figure-card" align="center">
  <img src="img/web-civil-sos.png" alt="Tela de SOS no navegador" width="620">
  <p class="figure-caption"><em>Figura 13 — Tela de SOS Cidadão no navegador.</em></p>
</div>

---

## 7. Conta, Ajustes, Aba Sobre e Privacidade (LGPD)

<div class="callout callout-success">
  <ul>
    <li><strong>Zero conta obrigatória:</strong> o banhista não precisa criar cadastro para consultar o mapa ou acionar o SOS.</li>
    <li><strong>Coleta de ocupação opcional:</strong> pode ser ligada ou desligada a qualquer momento na aba <strong>Conta</strong>.</li>
    <li><strong>Aba Sobre:</strong> exibe a versão atual do aplicativo (<code>1.2.0</code>), licença <strong>MIT (Open Source)</strong> e compromissos de privacidade.</li>
    <li><strong>Sem rastreamento histórico:</strong> sua localização nunca é salva no histórico local do aparelho ou navegador.</li>
  </ul>
</div>

<div class="figure-card" align="center">
  <img src="img/mobile-civil-conta.jpeg" alt="Aba Conta e ajustes no smartphone" width="240">
  <p class="figure-caption"><em>Figura 14 — Aba Conta e ajustes no smartphone com controle de coleta anônima, aviso 193 e resumo LGPD.</em></p>
</div>
